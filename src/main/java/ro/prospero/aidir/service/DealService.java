package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.DealDTO;
import ro.prospero.aidir.data.DealPayload;
import ro.prospero.aidir.data.DealPayload.PlacementContent;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.DealSummaryDTO;
import ro.prospero.aidir.data.DealSummaryDTO.PlacementSchedule;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.exception.SlotUnavailableException;
import ro.prospero.aidir.jooq.generated.tables.records.DealRecord;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import static ro.prospero.aidir.jooq.generated.Tables.CATEGORY;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL_PLACEMENT;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL;

/**
 * A vendor's own deals: saving drafts, submitting them for review, and deleting the ones not yet approved.
 *
 * <p>Every query is scoped by the account as well as the id, so another vendor's deal answers exactly as a
 * deal that does not exist - a 404. Only draft and rejected deals can be changed; saving a rejected deal
 * makes it a draft again.
 *
 * <p>Transactions are jOOQ's, for the reason given on {@link VendorOnboardingService}. Logos are written
 * inside them, because their directory is named after the deal id, and removed again if the transaction
 * fails. Logos a save replaces are only deleted after it commits, so a failed save leaves the old ones.
 */
@Service
public class DealService {
    private static final String DEAL_DIR = "deals/";

    /**
     * Raster images only. The storage service would take an SVG too, but /media serves from our own origin
     * and a vendor-supplied SVG can carry script.
     */
    private static final Set<String> LOGO_TYPES = Set.of("image/png", "image/jpeg", "image/webp");

    private final DSLContext dslContext;
    private final DealRows dealRows;
    private final FileStorageService fileStorageService;
    private final DealSlotHoldService dealSlotHolds;

    public DealService(DSLContext dslContext, DealRows dealRows, FileStorageService fileStorageService,
                       DealSlotHoldService dealSlotHolds) {
        this.dslContext = dslContext;
        this.dealRows = dealRows;
        this.fileStorageService = fileStorageService;
        this.dealSlotHolds = dealSlotHolds;
    }

    public List<DealSummaryDTO> list(long accountId) {
        return dealRows.read(dslContext, DEAL.ACCOUNT_ID.eq(accountId), DEAL.UPDATED_AT.desc())
                       .stream()
                       .map(stored -> summaryOf(stored.deal()))
                       .toList();
    }

    public DealDTO get(long accountId, long dealId) {
        return dealRows.readOne(dslContext, DEAL.ID.eq(dealId).and(DEAL.ACCOUNT_ID.eq(accountId)))
                       .map(DealRows.StoredDeal::deal)
                       .orElseThrow(() -> notFound(dealId));
    }

    /** @param logo the new logo file, or null for none */
    public DealDTO create(long accountId, DealPayload payload, MultipartFile logo) {
        checkPayload(payload, logo);

        List<String> storedPaths = new ArrayList<>();
        long dealId;
        try {
            dealId = dslContext.transactionResult(cfg -> {
                DSLContext tx = DSL.using(cfg);
                Long id = tx.insertInto(DEAL)
                            .set(DEAL.ACCOUNT_ID, accountId)
                            .set(DEAL.SPONSORED, payload.sponsored())
                            .set(DEAL.SPONSORED_LABEL, payload.sponsoredLabel())
                            .set(DEAL.CAMPAIGN, payload.campaign())
                            .set(DEAL.INTERNAL_CAMPAIGN_ID, payload.internalCampaignId())
                            .set(DEAL.PRODUCT_NAME, payload.productName())
                            .set(DEAL.CATEGORY, payload.category())
                            .set(DEAL.BRAND, payload.brand())
                            .set(DEAL.SHORT_DESCRIPTION, payload.description())
                            .set(DEAL.LONG_DESCRIPTION, payload.longDescription())
                            .returningResult(DEAL.ID)
                            .fetchOne(DEAL.ID);
                if (id == null) {
                    throw new IllegalStateException("Creating the deal returned no id");
                }
                if (logo != null) {
                    String logoPath = storeLogo(id, logo, storedPaths);
                    tx.update(DEAL).set(DEAL.LOGO_PATH, logoPath).where(DEAL.ID.eq(id)).execute();
                }
                writePlacements(tx, id, payload);
                return id;
            });
        } catch (RuntimeException exception) {
            storedPaths.forEach(fileStorageService::delete);
            throw exception;
        }
        return get(accountId, dealId);
    }

    /**
     * Replaces the deal's content with the payload's, and makes it a draft. The logo is, in order: the new
     * file, the one the deal already had if the payload still names it, or none.
     */
    public DealDTO update(long accountId, long dealId, DealPayload payload, MultipartFile logo) {
        checkPayload(payload, logo);

        List<String> storedPaths = new ArrayList<>();
        String supersededPath;
        try {
            supersededPath = dslContext.transactionResult(cfg -> {
                DSLContext tx = DSL.using(cfg);
                requireEditable(lockOwned(tx, accountId, dealId));

                String previousLogo = dealRows.logoPath(tx, dealId);
                String logoPath = logo != null
                        ? storeLogo(dealId, logo, storedPaths)
                        : payload.logoUrl() != null ? previousLogo : null;
                tx.update(DEAL)
                  .set(DEAL.STATUS, DealStatus.DRAFT.wire())
                  .set(DEAL.SPONSORED, payload.sponsored())
                  .set(DEAL.SPONSORED_LABEL, payload.sponsoredLabel())
                  .set(DEAL.CAMPAIGN, payload.campaign())
                  .set(DEAL.INTERNAL_CAMPAIGN_ID, payload.internalCampaignId())
                  .set(DEAL.PRODUCT_NAME, payload.productName())
                  .set(DEAL.CATEGORY, payload.category())
                  .set(DEAL.BRAND, payload.brand())
                  .set(DEAL.SHORT_DESCRIPTION, payload.description())
                  .set(DEAL.LOGO_PATH, logoPath)
                  .set(DEAL.LONG_DESCRIPTION, payload.longDescription())
                  .setNull(DEAL.REJECTION_REASON)
                  .set(DEAL.UPDATED_AT, OffsetDateTime.now())
                  .where(DEAL.ID.eq(dealId))
                  .execute();
                tx.deleteFrom(DEAL_PLACEMENT).where(DEAL_PLACEMENT.DEAL_ID.eq(dealId)).execute();
                writePlacements(tx, dealId, payload);

                return Objects.equals(previousLogo, logoPath) ? null : previousLogo;
            });
        } catch (RuntimeException exception) {
            storedPaths.forEach(fileStorageService::delete);
            throw exception;
        }
        if (supersededPath != null) {
            fileStorageService.delete(supersededPath);
        }
        return get(accountId, dealId);
    }

    /**
     * Sends the deal to review once it is complete, booking its limited placements for good: a pending deal
     * keeps its dates while it waits, and loses them only if it is rejected. What is checked is the deal as
     * saved, not anything the request carries: the form saves before it submits.
     *
     * @param holdId the submitting form's hold, released once the deal is booked so that nothing it held
     *               for placements the deal no longer has lingers; null when there is none
     */
    public DealDTO submit(long accountId, long dealId, UUID holdId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            requireEditable(lockOwned(tx, accountId, dealId));
            requirePublishedTool(tx, accountId);

            DealDTO deal = dealRows.readOne(tx, DEAL.ID.eq(dealId))
                                   .map(DealRows.StoredDeal::deal)
                                   .orElseThrow(() -> notFound(dealId));
            List<String> violations = DealSubmissionRules.check(deal.placements(),
                                                                DealSubmissionRules.Basics.of(deal),
                                                                deal.perPlacement(), LocalDate.now());
            if (!violations.isEmpty()) {
                throw new ApiPayloadValidationException("This deal is not ready to submit yet.", violations);
            }

            OffsetDateTime now = OffsetDateTime.now();
            List<String> unavailable = dealSlotHolds.bookForSubmit(tx, accountId, deal, now);
            if (!unavailable.isEmpty()) {
                throw new SlotUnavailableException(unavailable);
            }

            tx.update(DEAL)
              .set(DEAL.STATUS, DealStatus.PENDING.wire())
              .set(DEAL.SUBMITTED_AT, now)
              .set(DEAL.UPDATED_AT, now)
              .setNull(DEAL.REJECTION_REASON)
              .where(DEAL.ID.eq(dealId))
              .execute();
        });
        if (holdId != null) {
            dealSlotHolds.deleteHold(accountId, holdId);
        }
        return get(accountId, dealId);
    }

    public void delete(long accountId, long dealId) {
        String logoPath = dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            requireEditable(lockOwned(tx, accountId, dealId));
            String path = dealRows.logoPath(tx, dealId);
            // The placements go with it: deal_placement cascades, and on to any bookings.
            tx.deleteFrom(DEAL).where(DEAL.ID.eq(dealId)).execute();
            return path;
        });
        if (logoPath != null) {
            fileStorageService.delete(logoPath);
        }
    }

    /** Inserts a row per chosen placement. */
    private void writePlacements(DSLContext tx, long dealId, DealPayload payload) {
        for (Placement placement : new LinkedHashSet<>(payload.placements())) {
            dealRows.insertPlacement(tx, dealId, placement, payload.perPlacement().get(placement.wire()));
        }
    }

    /** A fresh name per upload, so a replaced logo is never served from a cache under the old one's URL. */
    private String storeLogo(long dealId, MultipartFile logo, List<String> storedPaths) {
        String path = fileStorageService.storeImage(logo, DEAL_DIR + dealId,
                                                    "logo-" + UUID.randomUUID().toString().substring(0, 8));
        storedPaths.add(path);
        return path;
    }

    /**
     * What Bean Validation cannot say about the payload: that its content belongs to placements it chose,
     * that the category exists and that the logo is an image we serve.
     */
    private void checkPayload(DealPayload payload, MultipartFile logo) {
        List<String> violations = new ArrayList<>();
        Set<String> chosen = new HashSet<>();
        payload.placements().forEach(placement -> chosen.add(placement.wire()));

        payload.perPlacement().keySet().forEach(key -> {
            if (Placement.find(key).isEmpty()) {
                violations.add("perPlacement." + key + ": not a placement");
            } else if (!chosen.contains(key)) {
                violations.add("perPlacement." + key + ": the placement is not chosen");
            }
        });

        if (logo != null && !isLogoType(logo)) {
            violations.add("logo: the logo must be a PNG, JPEG or WebP image");
        }

        String category = payload.category();
        if (category != null && !dslContext.fetchExists(CATEGORY, CATEGORY.NAME.eq(category))) {
            violations.add("category: unknown category '" + category + "'");
        }

        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the deal failed.", violations);
        }
    }

    private static boolean isLogoType(MultipartFile file) {
        String type = file.getContentType();
        return type != null && LOGO_TYPES.contains(type.toLowerCase(Locale.ROOT).trim());
    }

    /** Locked so two saves of the same deal - two tabs, a double click - apply one after the other. */
    private static DealRecord lockOwned(DSLContext tx, long accountId, long dealId) {
        DealRecord deal = tx.selectFrom(DEAL)
                            .where(DEAL.ID.eq(dealId))
                            .and(DEAL.ACCOUNT_ID.eq(accountId))
                            .forUpdate()
                            .fetchOne();
        if (deal == null) {
            throw notFound(dealId);
        }
        return deal;
    }

    private static void requireEditable(DealRecord deal) {
        DealStatus status = DealStatus.fromWire(deal.getStatus());
        if (!status.editable()) {
            String detail = status == DealStatus.PENDING
                    ? "This deal is waiting for review and can't be changed."
                    : "This deal has been approved and can't be changed.";
            throw new ResponseStatusException(HttpStatus.CONFLICT, detail);
        }
    }

    /**
     * A vendor's account exists from onboarding, before its tool is approved. The deal form says so up front;
     * this is what holds if the request arrives some other way.
     */
    private static void requirePublishedTool(DSLContext tx, long accountId) {
        if (!tx.fetchExists(TOOL, TOOL.ACCOUNT_ID.eq(accountId).and(TOOL.PUBLISHED.isTrue()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                              "Your tool must be approved and listed before you can submit a deal.");
        }
    }

    private static DealSummaryDTO summaryOf(DealDTO deal) {
        PlacementContent banner = deal.perPlacement().get(Placement.BANNER.wire());
        String title = firstNonBlank(deal.productName(), banner == null ? null : banner.info().line1());
        return new DealSummaryDTO(deal.id(), deal.status(), title, deal.placements(), schedulesOf(deal),
                                  deal.campaign(), deal.rejectionReason(), deal.createdAt(), deal.updatedAt(),
                                  deal.submittedAt(), deal.reviewedAt());
    }

    private static List<PlacementSchedule> schedulesOf(DealDTO deal) {
        List<PlacementSchedule> schedules = new ArrayList<>();
        for (Placement placement : deal.placements()) {
            PlacementContent content = deal.perPlacement().get(placement.wire());
            if (content == null || content.schedule().startDate() == null) {
                continue;
            }
            LocalDate start = content.schedule().startDate();
            Integer days = content.schedule().durationDays();
            LocalDate end = days == null ? null : start.plusDays(days - 1L);
            schedules.add(new PlacementSchedule(placement, start, end));
        }
        return schedules;
    }

    private static String firstNonBlank(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static ResponseStatusException notFound(long dealId) {
        return new ResponseStatusException(HttpStatus.NOT_FOUND, "No deal with id " + dealId);
    }
}
