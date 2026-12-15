package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.DealDTO;
import ro.prospero.aidir.data.DealPayload;
import ro.prospero.aidir.data.DealReviewDTO;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.exception.SlotUnavailableException;
import ro.prospero.aidir.jooq.generated.tables.records.DealRecord;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

import static ro.prospero.aidir.jooq.generated.Tables.DEAL;
import static ro.prospero.aidir.jooq.generated.Tables.DEAL_PLACEMENT;

/**
 * The admin's side of deals: the queue of submitted deals and the verdict on each. An approved deal goes
 * live on the dates its placements were scheduled for, which it booked when it was submitted. Nothing is
 * copied anywhere, because an approved deal can no longer change.
 */
@Service
public class DealReviewService {
    /** The internal campaign id the Dev Console's promo slot filler gives its deals, so it can clear them. */
    public static final String DEV_PROMO_CAMPAIGN = "dev-promo-slots";

    private static final Logger LOGGER = LoggerFactory.getLogger(DealReviewService.class);

    private final DSLContext dslContext;
    private final DealRows dealRows;
    private final DealService dealService;
    private final DevVendorAccounts devVendors;
    private final VendorContacts vendorContacts;
    private final PromoBookingService promoBookings;
    private final DealSlotHoldService dealSlotHolds;
    private final FileStorageService fileStorageService;

    public DealReviewService(DSLContext dslContext, DealRows dealRows, DealService dealService,
                             DevVendorAccounts devVendors, VendorContacts vendorContacts,
                             PromoBookingService promoBookings, DealSlotHoldService dealSlotHolds,
                             FileStorageService fileStorageService) {
        this.dslContext = dslContext;
        this.dealRows = dealRows;
        this.dealService = dealService;
        this.devVendors = devVendors;
        this.vendorContacts = vendorContacts;
        this.promoBookings = promoBookings;
        this.dealSlotHolds = dealSlotHolds;
        this.fileStorageService = fileStorageService;
    }

    /** The deals waiting for a verdict, oldest submission first. */
    public List<DealReviewDTO> queue() {
        List<DealRows.StoredDeal> pending = dealRows.read(dslContext,
                                                          DEAL.STATUS.eq(DealStatus.PENDING.wire()),
                                                          DEAL.SUBMITTED_AT.asc());
        if (pending.isEmpty()) {
            return List.of();
        }

        Map<Long, VendorContacts.Contact> vendors =
                vendorContacts.of(pending.stream().map(DealRows.StoredDeal::accountId).toList());

        return pending.stream().map(stored -> {
            VendorContacts.Contact vendor = VendorContacts.orUnknown(vendors, stored.accountId());
            return new DealReviewDTO(stored.deal(), stored.accountId(), vendor.name(), vendor.email());
        }).toList();
    }

    /** Approving twice is the same as approving once; approving anything not pending is a conflict. */
    public void approve(long dealId) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            DealStatus status = DealStatus.fromWire(lock(tx, dealId).getStatus());
            if (status == DealStatus.APPROVED) {
                return;
            }
            requirePending(status, dealId);

            tx.update(DEAL)
              .set(DEAL.STATUS, DealStatus.APPROVED.wire())
              .set(DEAL.REVIEWED_AT, OffsetDateTime.now())
              .setNull(DEAL.REJECTION_REASON)
              .where(DEAL.ID.eq(dealId))
              .execute();
        });
    }

    /** A rejected deal gives up the dates it booked: it is a draft again until resubmitted, and books anew then. */
    public void reject(long dealId, String reason) {
        dslContext.transaction(cfg -> {
            DSLContext tx = DSL.using(cfg);
            requirePending(DealStatus.fromWire(lock(tx, dealId).getStatus()), dealId);
            promoBookings.deleteBookingsOf(tx, SubjectKind.DEAL, dealId);

            tx.update(DEAL)
              .set(DEAL.STATUS, DealStatus.REJECTED.wire())
              .set(DEAL.REVIEWED_AT, OffsetDateTime.now())
              .set(DEAL.REJECTION_REASON, reason.trim())
              .where(DEAL.ID.eq(dealId))
              .execute();
        });
    }

    /**
     * Approves the whole queue, one deal at a time through {@link #approve}. A deal that fails is logged and
     * left queued rather than stopping the sweep. Meant for development.
     */
    public void devApproveAll() {
        List<Long> pending = dslContext.select(DEAL.ID)
                                       .from(DEAL)
                                       .where(DEAL.STATUS.eq(DealStatus.PENDING.wire()))
                                       .orderBy(DEAL.SUBMITTED_AT.asc())
                                       .fetch(DEAL.ID);
        for (Long dealId : pending) {
            try {
                approve(dealId);
            } catch (RuntimeException e) {
                LOGGER.warn("Could not approve deal {} while approving the queue", dealId, e);
            }
        }
    }

    /**
     * Creates and submits a deal on behalf of a vendor account, through the same calls the vendor's own
     * Save and Submit make, for the vendor {@link DevVendorAccounts#withPublishedToolAt} picks. Meant for
     * development: the admin has no deals of its own.
     *
     * @param startedDaysAgo moves the deal's start dates back once it is submitted, for a deal that is already
     *                       under way or over, which the form's validation rightly refuses; null leaves them
     */
    public DealDTO devSubmit(int vendorIndex, Integer startedDaysAgo, DealPayload payload, MultipartFile logo) {
        return createAndSubmit(devVendors.withPublishedToolAt(vendorIndex), startedDaysAgo, payload, logo);
    }

    /**
     * Like {@link #devSubmit}, but for one vendor named by email, so a developer can sign in as that vendor
     * and find the deal under their own deals.
     */
    public DealDTO devSubmitAs(String vendorEmail, Integer startedDaysAgo, DealPayload payload, MultipartFile logo) {
        return createAndSubmit(devVendors.byEmail(vendorEmail), startedDaysAgo, payload, logo);
    }

    /**
     * A submitted deal is booked into its slots from the dates it was submitted with, so moving it back moves
     * its bookings too, and the days it lands on must have room for it. A deal that finds no room, now or on
     * the days it is moved to, is deleted again rather than left behind, and the request is a 409.
     */
    private DealDTO createAndSubmit(long accountId, Integer startedDaysAgo, DealPayload payload, MultipartFile logo) {
        DealDTO draft = dealService.create(accountId, payload, logo);
        DealDTO submitted;
        try {
            submitted = dealService.submit(accountId, draft.id(), null);
        } catch (SlotUnavailableException refused) {
            devDelete(draft.id());
            throw refused;
        }
        if (startedDaysAgo == null || startedDaysAgo <= 0) {
            return submitted;
        }
        try {
            dslContext.transaction(cfg -> {
                DSLContext tx = DSL.using(cfg);
                // Subtracting whole days from a date stays a date in Postgres, and end_date follows as a
                // generated column.
                tx.update(DEAL_PLACEMENT)
                  .set(DEAL_PLACEMENT.START_DATE,
                       DSL.field("{0} - {1}", SQLDataType.LOCALDATE, DEAL_PLACEMENT.START_DATE,
                                 DSL.inline(startedDaysAgo)))
                  .where(DEAL_PLACEMENT.DEAL_ID.eq(submitted.id()))
                  .execute();
                if (!dealSlotHolds.devShiftBack(tx, submitted.id(), startedDaysAgo)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                                                      "No room to start this deal " + startedDaysAgo
                                                      + " days ago: its slots were already booked then.");
                }
            });
        } catch (RuntimeException refused) {
            devDelete(submitted.id());
            throw refused;
        }
        return dealService.get(accountId, submitted.id());
    }

    /** Deletes the deals the Dev Console's promo slot filler made, with the slots they booked. */
    public int devClearPromos() {
        List<Long> ids = dslContext.select(DEAL.ID)
                                   .from(DEAL)
                                   .where(DEAL.INTERNAL_CAMPAIGN_ID.eq(DEV_PROMO_CAMPAIGN))
                                   .fetch(DEAL.ID);
        ids.forEach(this::devDelete);
        return ids.size();
    }

    /** Whatever the deal's status. Its placements and bookings go with it: both cascade. */
    private void devDelete(long dealId) {
        String logoPath = dslContext.transactionResult(cfg -> {
            DSLContext tx = DSL.using(cfg);
            String path = dealRows.logoPath(tx, dealId);
            tx.deleteFrom(DEAL).where(DEAL.ID.eq(dealId)).execute();
            return path;
        });
        if (logoPath != null) {
            fileStorageService.delete(logoPath);
        }
    }

    private static DealRecord lock(DSLContext tx, long dealId) {
        DealRecord deal = tx.selectFrom(DEAL).where(DEAL.ID.eq(dealId)).forUpdate().fetchOne();
        if (deal == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No deal with id " + dealId);
        }
        return deal;
    }

    private static void requirePending(DealStatus status, long dealId) {
        if (status != DealStatus.PENDING) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                                              "Deal " + dealId + " is " + status.wire() + ", not waiting for review");
        }
    }
}
