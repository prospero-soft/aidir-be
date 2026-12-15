package ro.prospero.aidir.data;

import java.util.List;

/**
 * The deals in each promo slot today, in the order they were booked and never more than the slot has room
 * for. Mirrors PublicDealSlots in aidir-fe (src/types/deal.ts).
 */
public record PublicDealSlotsDTO(List<PublicDealDTO> banner,
                                 List<PublicDealDTO> homepage,
                                 List<PublicDealDTO> spotlights) {
}
