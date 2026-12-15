package ro.prospero.aidir.service;

import ro.prospero.aidir.data.DealPayload;
import ro.prospero.aidir.data.DealPayload.Schedule;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.data.ToolPromotionDTO;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Whether a saved tool promotion is complete enough to send to review. Its copy is optional - the listing's
 * stands in - so what is checked is the schedule of every placement, and the category the browse-category
 * placement needs. Violations are in the {@code field: message} form the deal form already shows.
 */
public final class ToolPromotionSubmissionRules {
    private ToolPromotionSubmissionRules() {
    }

    /** @param toolCategories the categories of the listing promoted, which the category must be one of */
    public static List<String> check(ToolPromotionDTO promotion, List<String> toolCategories, LocalDate today) {
        List<String> violations = new ArrayList<>();
        if (promotion.placements().isEmpty()) {
            violations.add("placements: Choose at least one placement");
        }

        for (ToolPlacement placement : promotion.placements()) {
            String prefix = placement.wire() + ".";
            Schedule schedule = promotion.schedules().get(placement.wire());
            if (schedule == null || schedule.durationDays() == null
                || !DealSubmissionRules.SCHEDULE_DAYS.contains(schedule.durationDays())) {
                violations.add(prefix + "durationDays: Choose a duration");
            }
            if (schedule == null || schedule.startDate() == null) {
                violations.add(prefix + "startDate: Choose a start date");
            } else if (schedule.startDate().isBefore(today)) {
                violations.add(prefix + "startDate: " + DealPayload.PAST_START);
            }
        }

        if (promotion.placements().contains(ToolPlacement.BROWSE_CATEGORY)) {
            String category = promotion.category();
            if (category == null || category.isBlank()) {
                violations.add("category: Choose the category to lead");
            } else if (!toolCategories.contains(category)) {
                violations.add("category: Choose one of your tool's categories");
            }
        }
        return violations;
    }
}
