package ro.prospero.aidir.data;

/** A promo slot as the admin calendar lists it. {@code scopeKind} is "none" or "category". */
public record PromoSlotDTO(String code, String label, int positions, int sharesPerPosition, String scopeKind,
                           String subjectKind) {
}
