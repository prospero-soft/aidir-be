package ro.prospero.aidir.service;

import ro.prospero.aidir.data.NewsletterEditionStatus;

import java.util.Optional;

import static ro.prospero.aidir.data.NewsletterEditionStatus.APPROVED;
import static ro.prospero.aidir.data.NewsletterEditionStatus.CHANGES_REQUESTED;
import static ro.prospero.aidir.data.NewsletterEditionStatus.DRAFT;
import static ro.prospero.aidir.data.NewsletterEditionStatus.IN_REVIEW;
import static ro.prospero.aidir.data.NewsletterEditionStatus.SENT;

/**
 * Where each step of an edition's review takes it. A submission can be withdrawn while it waits, and an
 * approved edition reopened until it is sent; both go back to draft, so either needs a fresh review. Sent is
 * final.
 */
public final class NewsletterEditionTransitions {
    private NewsletterEditionTransitions() {
    }

    public enum Action {
        SUBMIT,
        WITHDRAW,
        APPROVE,
        REQUEST_CHANGES,
        REOPEN,
        MARK_SENT
    }

    /** Empty when the step does not apply to an edition in {@code from}. */
    public static Optional<NewsletterEditionStatus> next(NewsletterEditionStatus from, Action action) {
        NewsletterEditionStatus to = switch (action) {
            case SUBMIT -> from.editable() ? IN_REVIEW : null;
            case WITHDRAW -> from == IN_REVIEW ? DRAFT : null;
            case APPROVE -> from == IN_REVIEW ? APPROVED : null;
            case REQUEST_CHANGES -> from == IN_REVIEW ? CHANGES_REQUESTED : null;
            case REOPEN -> from == APPROVED ? DRAFT : null;
            case MARK_SENT -> from == APPROVED ? SENT : null;
        };
        return Optional.ofNullable(to);
    }

    /** The review is a second pair of eyes: whoever submitted the edition cannot also pass judgement on it. */
    public static boolean reviewableBy(Long submittedBy, long reviewer) {
        return submittedBy == null || submittedBy != reviewer;
    }
}
