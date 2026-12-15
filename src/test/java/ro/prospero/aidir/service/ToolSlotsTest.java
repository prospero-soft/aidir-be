package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.Placement;
import ro.prospero.aidir.data.PromoSlot;
import ro.prospero.aidir.data.PromoSlot.SubjectKind;
import ro.prospero.aidir.data.ToolPlacement;

import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

class ToolSlotsTest {

    @Test
    void everyToolPlacementSellsAToolSlot() {
        for (ToolPlacement placement : ToolPlacement.values()) {
            assertThat(ToolSlots.slotOf(placement).subjectKind()).isEqualTo(SubjectKind.TOOL);
        }
    }

    @Test
    void noDealPlacementSellsAToolSlot() {
        Arrays.stream(Placement.values())
              .forEach(placement -> DealSlots.slotOf(placement)
                                             .ifPresent(slot -> assertThat(slot.subjectKind())
                                                     .isEqualTo(SubjectKind.DEAL)));
    }

    @Test
    void theTopOfADirectoryCategoryIsHeldPerCategory() {
        PromoSlot slot = ToolSlots.slotOf(ToolPlacement.BROWSE_CATEGORY);

        assertThat(slot).isEqualTo(PromoSlot.BROWSE_TOP_CATEGORY);
        assertThat(slot.scopeOf("Coding")).isEqualTo("Coding");
        assertThat(ToolSlots.slotOf(ToolPlacement.HOME_DIRECTORY).scopeOf("Coding")).isEmpty();
    }
}
