package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import ro.prospero.aidir.data.NewsletterEditionStatus;
import ro.prospero.aidir.service.NewsletterEditionTransitions.Action;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static ro.prospero.aidir.data.NewsletterEditionStatus.APPROVED;
import static ro.prospero.aidir.data.NewsletterEditionStatus.CHANGES_REQUESTED;
import static ro.prospero.aidir.data.NewsletterEditionStatus.DRAFT;
import static ro.prospero.aidir.data.NewsletterEditionStatus.IN_REVIEW;
import static ro.prospero.aidir.data.NewsletterEditionStatus.SENT;

class NewsletterEditionTransitionsTest {

    /** Every move there is, by where it starts; any pair not listed here is refused. */
    private static final Map<NewsletterEditionStatus, Map<Action, NewsletterEditionStatus>> LEGAL = Map.of(
            DRAFT, Map.of(Action.SUBMIT, IN_REVIEW),
            CHANGES_REQUESTED, Map.of(Action.SUBMIT, IN_REVIEW),
            IN_REVIEW, Map.of(Action.WITHDRAW, DRAFT,
                              Action.APPROVE, APPROVED,
                              Action.REQUEST_CHANGES, CHANGES_REQUESTED),
            APPROVED, Map.of(Action.REOPEN, DRAFT,
                             Action.MARK_SENT, SENT),
            SENT, Map.of());

    @ParameterizedTest
    @EnumSource(NewsletterEditionStatus.class)
    void eachStatusAllowsExactlyItsOwnMoves(NewsletterEditionStatus from) {
        for (Action action : Action.values()) {
            assertThat(NewsletterEditionTransitions.next(from, action))
                    .as("%s from %s", action, from)
                    .isEqualTo(Optional.ofNullable(LEGAL.get(from).get(action)));
        }
    }

    @Test
    void theSubmitterCannotReviewTheirOwnEdition() {
        assertThat(NewsletterEditionTransitions.reviewableBy(7L, 7L)).isFalse();
        assertThat(NewsletterEditionTransitions.reviewableBy(7L, 8L)).isTrue();
    }
}
