package ro.prospero.aidir.data;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * An edition as the composer and the review queue show it: every section of its target's template in order,
 * each with what the edition put in it. {@code reviewNote} is the last round's request for changes.
 * Mirrors NewsletterEdition in aidir-fe (src/types/newsletter.ts).
 */
public record NewsletterEditionDTO(long id,
                                   String target,
                                   NewsletterEditionStatus status,
                                   String title,
                                   String subject,
                                   String preheader,
                                   LocalDate plannedSendDate,
                                   Integer issueNumber,
                                   String reviewNote,
                                   EditorDTO createdBy,
                                   EditorDTO submittedBy,
                                   EditorDTO reviewedBy,
                                   EditorDTO sentBy,
                                   OffsetDateTime createdAt,
                                   OffsetDateTime updatedAt,
                                   OffsetDateTime submittedAt,
                                   OffsetDateTime reviewedAt,
                                   OffsetDateTime sentAt,
                                   List<Section> sections) {

    /** A content section has {@code items} and no {@code copy}; an editorial one no items, and copy once written. */
    public record Section(String code, List<Item> items, Copy copy) {
    }

    /**
     * {@code currentScore} is the candidate's composite now, and null once the item has left the library.
     * {@code warnings} are what the editor should look at before sending: content that is no longer live, a
     * deal not running on the planned date, content featured recently or listed in another open edition.
     */
    public record Item(NewsletterContentKind kind,
                       long contentId,
                       NewsletterContentDTO content,
                       String headlineOverride,
                       String blurbOverride,
                       BigDecimal scoreAtPick,
                       BigDecimal currentScore,
                       boolean inLibrary,
                       List<String> warnings) {
    }

    public record Copy(String headingOverride, List<ArticleBlock> body) {
    }
}
