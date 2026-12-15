package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.service.ToolBrowseService.PageSplit;

import static org.assertj.core.api.Assertions.assertThat;

/** Promoted rows lead the whole result, so each page takes what is left of them and then the organic rows. */
class ToolBrowsePageSplitTest {

    @Test
    void theFirstPageLeadsWithThePromotedRows() {
        assertThat(PageSplit.of(3, 0, 10)).isEqualTo(new PageSplit(0, 3, 0, 7));
    }

    @Test
    void laterPagesCarryOnWhereTheOrganicRowsLeftOff() {
        assertThat(PageSplit.of(3, 10, 10)).isEqualTo(new PageSplit(3, 3, 7, 10));
        assertThat(PageSplit.of(3, 20, 10)).isEqualTo(new PageSplit(3, 3, 17, 10));
    }

    @Test
    void morePromotedRowsThanAPageSpillOntoTheNext() {
        assertThat(PageSplit.of(5, 0, 2)).isEqualTo(new PageSplit(0, 2, 0, 0));
        assertThat(PageSplit.of(5, 4, 2)).isEqualTo(new PageSplit(4, 5, 0, 1));
        assertThat(PageSplit.of(5, 6, 2)).isEqualTo(new PageSplit(5, 5, 1, 2));
    }

    @Test
    void withNothingPromotedThePageIsAllOrganic() {
        assertThat(PageSplit.of(0, 20, 10)).isEqualTo(new PageSplit(0, 0, 20, 10));
    }
}
