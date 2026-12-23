package ro.prospero.aidir.data;

/** Content the library's picker offers. {@code candidateId} is set when it is already in the target's library. */
public record NewsletterSourceDTO(NewsletterContentDTO content,
                                  Long candidateId,
                                  NewsletterFeatureDTO inTarget,
                                  NewsletterFeatureDTO anyTarget) {
}
