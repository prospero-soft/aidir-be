package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Service;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PromotedToolsDTO;
import ro.prospero.aidir.data.ToolCardDTO;
import ro.prospero.aidir.jooq.generated.tables.records.ToolRecord;
import ro.prospero.aidir.service.PromoBookingService.Capacity;
import ro.prospero.aidir.service.PromoBookingService.SlotRun;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

import static ro.prospero.aidir.jooq.generated.Tables.PROMO_BOOKING;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL;
import static ro.prospero.aidir.jooq.generated.Tables.TOOL_PROMOTION;

/**
 * The tool slots as the public site reads them: the promotions running in each today, read from the firm
 * bookings rather than from the promotions' schedules, so a slot only ever shows what was booked into it.
 * The homepage directory and Featured Tools are filled up with the newest listings where too few are booked;
 * the Tool Spotlight is not. The directory's own slots are mixed into its results by {@link ToolBrowseService}.
 */
@Service
public class PublicToolPromotionService {
    /** The rows of the homepage's directory preview: as many as the slot has booked, then the newest listings. */
    static final int HOME_DIRECTORY_ROWS = 12;
    /** The rows of the tool pages' Featured Tools card. */
    static final int FEATURED_TOOLS_ROWS = 3;
    /** What a promoted row says when its promotion gave no label of its own. */
    static final String DEFAULT_LABEL = "Sponsored";

    private final DSLContext dslContext;
    private final ToolCards toolCards;
    private final PromoBookingService promoBookings;

    public PublicToolPromotionService(DSLContext dslContext, ToolCards toolCards, PromoBookingService promoBookings) {
        this.dslContext = dslContext;
        this.toolCards = toolCards;
        this.promoBookings = promoBookings;
    }

    /** A promoted tool, and what its promotion puts on its card. */
    public record Running(long toolId, ToolCards.Promotion promotion) {
    }

    /**
     * The approved promotions of published tools booked into the slot and scope today that are shown this
     * quarter-hour, in the order of their positions: each in its share of the day's turns (see
     * {@link PromoRotation}), and never more than the day has positions.
     */
    public List<Running> running(PromoSlot slot, String scope) {
        LocalDate today = LocalDate.now();
        Capacity capacity = promoBookings.capacity(dslContext, new SlotRun(slot, scope, today, today));
        List<Booked> booked = dslContext.select(TOOL_PROMOTION.TOOL_ID, TOOL_PROMOTION.SPONSORED_LABEL,
                                                TOOL_PROMOTION.HEADLINE, TOOL_PROMOTION.SHORT_DESCRIPTION,
                                                PROMO_BOOKING.SHARES)
                                        .from(PROMO_BOOKING)
                                        .join(TOOL_PROMOTION).on(TOOL_PROMOTION.ID.eq(PROMO_BOOKING.TOOL_PROMOTION_ID))
                                        .join(TOOL).on(TOOL.ID.eq(TOOL_PROMOTION.TOOL_ID))
                                        .where(PROMO_BOOKING.HOLD_ID.isNull())
                                        .and(PROMO_BOOKING.SLOT.eq(slot.code()))
                                        .and(PROMO_BOOKING.SCOPE.eq(scope))
                                        .and(PROMO_BOOKING.START_DATE.le(today))
                                        .and(PROMO_BOOKING.END_DATE.ge(today))
                                        .and(TOOL_PROMOTION.STATUS.eq(DealStatus.APPROVED.wire()))
                                        .and(TOOL.PUBLISHED.isTrue())
                                        .orderBy(PROMO_BOOKING.ID)
                                        .fetch(row -> new Booked(
                                                new Running(row.value1(),
                                                            new ToolCards.Promotion(labelOf(row.value2()),
                                                                                    blankToNull(row.value3()),
                                                                                    blankToNull(row.value4()))),
                                                row.value5()));
        return PromoRotation.shown(booked.stream().map(Booked::shares).toList(), capacity.sharesPerPosition(),
                                   capacity.positionsOn(today), PromoRotation.turnOf(LocalTime.now()))
                            .stream()
                            .map(index -> booked.get(index).running())
                            .toList();
    }

    private record Booked(Running running, int shares) {
    }

    /**
     * The promoted tools for the directory: the sponsored results, then, when the directory is narrowed to a
     * single category, the top of that category. A tool promoted in both is shown once, where it comes first.
     */
    public List<Running> forBrowse(List<String> categories) {
        List<Running> promoted = new ArrayList<>(running(PromoSlot.BROWSE_SPONSORED, ""));
        if (categories.size() == 1) {
            promoted.addAll(running(PromoSlot.BROWSE_TOP_CATEGORY, categories.getFirst()));
        }
        return distinct(promoted);
    }

    /**
     * @param exclude the tool whose page is asking, which its own Featured Tools leave out; null for none
     */
    public PromotedToolsDTO promoted(Long exclude) {
        List<Running> home = running(PromoSlot.HOME_DIRECTORY, "");
        List<Running> featured = running(PromoSlot.TOOL_FEATURED, "")
                .stream()
                .filter(entry -> exclude == null || entry.toolId() != exclude)
                .toList();
        List<Running> spotlight = running(PromoSlot.TOOL_SPOTLIGHT, "");
        return new PromotedToolsDTO(filled(home, HOME_DIRECTORY_ROWS, null),
                                    filled(featured, FEATURED_TOOLS_ROWS, exclude),
                                    toolCards.toCards(toolRows(spotlight.stream().map(Running::toolId).toList()),
                                                      promotions(spotlight)));
    }

    /** The promoted rows, then the newest listings that are neither promoted nor excluded, up to {@code rows}. */
    private List<ToolCardDTO> filled(List<Running> promoted, int rows, Long exclude) {
        List<Long> ids = new ArrayList<>(promoted.stream().map(Running::toolId).toList());
        if (exclude != null) {
            ids.add(exclude);
        }
        List<ToolRecord> organic = dslContext.selectFrom(TOOL)
                                             .where(TOOL.PUBLISHED.isTrue())
                                             .and(ids.isEmpty() ? DSL.noCondition() : TOOL.ID.notIn(ids))
                                             .orderBy(TOOL.APPROVED_AT.desc(), TOOL.ID.desc())
                                             .limit(Math.max(0, rows - promoted.size()))
                                             .fetch();
        List<ToolRecord> shown = new ArrayList<>(toolRows(promoted.stream().map(Running::toolId).toList()));
        shown.addAll(organic);
        return toolCards.toCards(shown, promotions(promoted));
    }

    /** The tool rows, in the order of {@code ids}. */
    public List<ToolRecord> toolRows(List<Long> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        Map<Long, ToolRecord> byId = dslContext.selectFrom(TOOL)
                                               .where(TOOL.ID.in(ids))
                                               .fetchMap(TOOL.ID);
        return ids.stream().map(byId::get).filter(Objects::nonNull).toList();
    }

    public static Map<Long, ToolCards.Promotion> promotions(Collection<Running> promoted) {
        return promoted.stream().collect(Collectors.toMap(Running::toolId, Running::promotion, (a, b) -> a));
    }

    private static List<Running> distinct(List<Running> promoted) {
        return List.copyOf(promoted.stream()
                                   .collect(Collectors.toMap(Running::toolId, Function.identity(), (a, b) -> a,
                                                             LinkedHashMap::new))
                                   .values());
    }

    private static String labelOf(String label) {
        String trimmed = blankToNull(label);
        return trimmed == null ? DEFAULT_LABEL : trimmed;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
