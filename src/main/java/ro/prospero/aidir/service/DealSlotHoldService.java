package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import ro.prospero.aidir.data.DealDTO;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.SlotAvailabilityDTO;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldRequest;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The deal slots as the deal form sees them: which dates a placement can still have, the positions held
 * while the vendor fills the form in, and the firm bookings a submitted deal makes. How holds and bookings
 * behave is {@link SlotSales}'s, over the deal placements.
 */
@Service
public class DealSlotHoldService {
    private final SlotSales<Placement> sales;

    public DealSlotHoldService(DSLContext dslContext,
                               PromoBookingService bookings,
                               @Value("${aidir.promo.hold-ttl}") Duration holdTtl,
                               @Value("${aidir.promo.max-hold-life}") Duration maxHoldLife) {
        this.sales = new SlotSales<>(dslContext, bookings, holdTtl, maxHoldLife,
                                     new SlotSales.Pool<>(SubjectKind.DEAL, DealSlots::slotOf, "deal"));
    }

    public SlotAvailabilityDTO<Placement> availability(long accountId, Placement placement, String category,
                                                       LocalDate from, LocalDate to) {
        return sales.availability(accountId, placement, category, from, to);
    }

    public SlotHoldDTO<Placement> holdOnly(long accountId, UUID holdId, SlotHoldRequest<Placement> request) {
        return sales.holdOnly(accountId, holdId, request);
    }

    public void deleteHold(long accountId, UUID holdId) {
        sales.deleteHold(accountId, holdId);
    }

    /**
     * Books the deal's limited placements for good, inside the transaction submitting it.
     *
     * @return the placements that could not be booked, as submission violations; when there are any, the
     *         caller must roll back, because the others have been booked
     */
    public List<String> bookForSubmit(DSLContext tx, long accountId, DealDTO deal, OffsetDateTime now) {
        List<SlotSales.Scheduled<Placement>> schedules = new ArrayList<>();
        for (Placement placement : deal.placements()) {
            var content = deal.perPlacement().get(placement.wire());
            Schedule schedule = content == null ? null : content.schedule();
            if (schedule != null) {
                schedules.add(new SlotSales.Scheduled<>(placement, schedule.startDate(), schedule.durationDays(),
                                                        schedule.shares()));
            }
        }
        return sales.book(tx, accountId, deal.id(), deal.category(), schedules, now);
    }

    /**
     * Moves a submitted deal's bookings back by whole days, for a development deal that is already under way,
     * and says whether they still fit where they landed. The caller rolls back when they do not.
     */
    public boolean devShiftBack(DSLContext tx, long dealId, int daysBack) {
        return sales.devShiftBack(tx, dealId, daysBack);
    }
}
