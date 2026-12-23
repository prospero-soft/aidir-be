package ro.prospero.aidir.data;

/** SCORE puts the unscored last; FEATURED puts the least recently featured first, the never featured before all. */
public enum NewsletterCandidateSort {
    SCORE,
    ADDED,
    FEATURED
}
