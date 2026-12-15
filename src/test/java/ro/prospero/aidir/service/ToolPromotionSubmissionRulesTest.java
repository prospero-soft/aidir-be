package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.DealStatus;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ToolPromotionSubmissionRulesTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 11);
    private static final List<String> TOOL_CATEGORIES = List.of("Coding", "Design");

    private static ToolPromotionDTO promotion(List<ToolPlacement> placements, String category,
                                              Map<String, Schedule> schedules) {
        return new ToolPromotionDTO(1L, DealStatus.DRAFT, 2L, placements, null, null, null, null, null, category,
                                    schedules, null, null, null, null, null, null);
    }

    @Test
    void aScheduledPromotionWithNoCopyIsReady() {
        ToolPromotionDTO ready = promotion(List.of(ToolPlacement.HOME_DIRECTORY), null,
                                           Map.of("home-directory", new Schedule(14, TODAY, null)));

        assertThat(ToolPromotionSubmissionRules.check(ready, TOOL_CATEGORIES, TODAY)).isEmpty();
    }

    @Test
    void aPromotionNeedsAPlacement() {
        assertThat(ToolPromotionSubmissionRules.check(promotion(List.of(), null, Map.of()), TOOL_CATEGORIES, TODAY))
                .containsExactly("placements: Choose at least one placement");
    }

    @Test
    void everyPlacementNeedsAWholeScheduleThatHasNotStarted() {
        ToolPromotionDTO unscheduled = promotion(List.of(ToolPlacement.HOME_DIRECTORY, ToolPlacement.FEATURED_TOOLS),
                                                 null,
                                                 Map.of("featured-tools", new Schedule(10, TODAY.minusDays(1), null)));

        assertThat(ToolPromotionSubmissionRules.check(unscheduled, TOOL_CATEGORIES, TODAY))
                .containsExactly("home-directory.durationDays: Choose a duration",
                                 "home-directory.startDate: Choose a start date",
                                 "featured-tools.durationDays: Choose a duration",
                                 "featured-tools.startDate: The start date can't be in the past");
    }

    @Test
    void theTopOfACategoryNeedsOneOfTheToolsCategories() {
        Map<String, Schedule> scheduled = Map.of("browse-category", new Schedule(7, TODAY, null));

        assertThat(ToolPromotionSubmissionRules.check(promotion(List.of(ToolPlacement.BROWSE_CATEGORY), null,
                                                                scheduled), TOOL_CATEGORIES, TODAY))
                .containsExactly("category: Choose the category to lead");
        assertThat(ToolPromotionSubmissionRules.check(promotion(List.of(ToolPlacement.BROWSE_CATEGORY), "Video",
                                                                scheduled), TOOL_CATEGORIES, TODAY))
                .containsExactly("category: Choose one of your tool's categories");
        assertThat(ToolPromotionSubmissionRules.check(promotion(List.of(ToolPlacement.BROWSE_CATEGORY), "Design",
                                                                scheduled), TOOL_CATEGORIES, TODAY))
                .isEmpty();
    }
}
