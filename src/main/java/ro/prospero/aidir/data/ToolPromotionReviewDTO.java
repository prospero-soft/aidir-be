package ro.prospero.aidir.data;

/**
 * A tool promotion in the admin's review queue, with the listing it promotes as the directory shows it, so
 * the reviewer can set the promotion's copy against the listing's. Mirrors ToolPromotionReview in aidir-fe.
 */
public record ToolPromotionReviewDTO(ToolPromotionDTO promotion,
                                     ToolCardDTO tool,
                                     long vendorId,
                                     String vendorName,
                                     String vendorEmail) {
}
