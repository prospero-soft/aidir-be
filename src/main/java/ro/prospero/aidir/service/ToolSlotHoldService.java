package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.SlotAvailabilityDTO;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldRequest;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The tool slots as the tool promotion form sees them, on the same terms as {@link DealSlotHoldService} sees
 * the deal slots. The two share the hold table, but not a slot: each form's hold only ever holds its own pool.
 */
@Service
public class ToolSlotHoldService {
    private final SlotSales<ToolPlacement> sales;

    public ToolSlotHoldService(DSLContext dslContext,
                               PromoBookingService bookings,
                               @Value("${aidir.promo.hold-ttl}") Duration holdTtl,
                               @Value("${aidir.promo.max-hold-life}") Duration maxHoldLife) {
        this.sales = new SlotSales<>(dslContext, bookings, holdTtl, maxHoldLife,
                                     new SlotSales.Pool<>(SubjectKind.TOOL,
                                                             placement -> Optional.of(ToolSlots.slotOf(placement)),
                                                             "promotion"));
    }

    public SlotAvailabilityDTO<ToolPlacement> availability(long accountId, ToolPlacement placement, String category,
                                                           LocalDate from, LocalDate to) {
        return sales.availability(accountId, placement, category, from, to);
    }

    public SlotHoldDTO<ToolPlacement> holdOnly(long accountId, UUID holdId,
                                                   SlotHoldRequest<ToolPlacement> request) {
        return sales.holdOnly(accountId, holdId, request);
    }

    public void deleteHold(long accountId, UUID holdId) {
        sales.deleteHold(accountId, holdId);
    }

    /**
     * Books the promotion's placements for good, inside the transaction submitting it.
     *
     * @return the placements that could not be booked, as submission violations; when there are any, the
     *         caller must roll back, because the others have been booked
     */
    public List<String> bookForSubmit(DSLContext tx, long accountId, ToolPromotionDTO promotion, OffsetDateTime now) {
        List<SlotSales.Scheduled<ToolPlacement>> schedules = new ArrayList<>();
        for (ToolPlacement placement : promotion.placements()) {
            Schedule schedule = promotion.schedules().get(placement.wire());
            if (schedule != null) {
                schedules.add(new SlotSales.Scheduled<>(placement, schedule.startDate(), schedule.durationDays(),
                                                        schedule.shares()));
            }
        }
        return sales.book(tx, accountId, promotion.id(), promotion.category(), schedules, now);
    }

    /** As {@link DealSlotHoldService#devShiftBack}, for a development promotion already under way. */
    public boolean devShiftBack(DSLContext tx, long promotionId, int daysBack) {
        return sales.devShiftBack(tx, promotionId, daysBack);
    }
}
