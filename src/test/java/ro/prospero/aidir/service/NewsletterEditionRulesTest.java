package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import ro.prospero.aidir.data.ArticleBlock;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterEditionPayload;
import ro.prospero.aidir.data.NewsletterEditionPayload.Copy;
import ro.prospero.aidir.data.NewsletterEditionPayload.Item;
import ro.prospero.aidir.data.NewsletterEditionPayload.Section;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static ro.prospero.aidir.data.NewsletterContentKind.ARTICLE;
import static ro.prospero.aidir.data.NewsletterContentKind.DEAL;
import static ro.prospero.aidir.data.NewsletterContentKind.TOOL;

class NewsletterEditionRulesTest {
    /** The ai-tools template as seeded. */
    private static final List<NewsletterTargetDTO.Section> TEMPLATE = List.of(
            editorial("intro", "Intro", 1500, true),
            content("top-pick", "Top pick", TOOL, 1, true),
            content("tools", "Tools of the week", TOOL, 8, false),
            editorial("editors-take", "Editor's take", 2500, false),
            content("reading", "Worth reading", ARTICLE, 4, false));

    private static final Set<NewsletterContentKey> LIBRARY = Set.of(new NewsletterContentKey(TOOL, 1),
                                                                 new NewsletterContentKey(TOOL, 2),
                                                                 new NewsletterContentKey(TOOL, 3),
                                                                 new NewsletterContentKey(ARTICLE, 10));

    private static NewsletterTargetDTO.Section editorial(String code, String label, int maxCharacters, boolean required) {
        return new NewsletterTargetDTO.Section(code, label, NewsletterSectionType.EDITORIAL, null, null, maxCharacters,
                                               required);
    }

    private static NewsletterTargetDTO.Section content(String code, String label, NewsletterContentKind kind,
                                                       int maxItems, boolean required) {
        return new NewsletterTargetDTO.Section(code, label, NewsletterSectionType.CONTENT, kind, maxItems, null, required);
    }

    private static NewsletterEditionPayload edition(String subject, Section... sections) {
        return new NewsletterEditionPayload("Week 1", subject, null, null, List.of(sections));
    }

    private static Section items(String code, Item... items) {
        return new Section(code, List.of(items), null);
    }

    private static Section copy(String code, String text) {
        return new Section(code, null, new Copy(null, text.isEmpty() ? List.of() : List.of(paragraph(text, null))));
    }

    private static Item item(NewsletterContentKind kind, long id) {
        return new Item(kind, id, null, null);
    }

    private static ArticleBlock paragraph(String text, String href) {
        return new ArticleBlock.Paragraph(List.of(new ArticleBlock.Inline(text, href, false, false)));
    }

    @Test
    void anEditionInsideItsTemplateSaves() {
        NewsletterEditionPayload payload = edition(null,
                                                   copy("intro", "Hello"),
                                                   items("top-pick", item(TOOL, 1)),
                                                   items("tools", item(TOOL, 2), item(TOOL, 3)),
                                                   items("reading", item(ARTICLE, 10)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY)).isEmpty();
    }

    @Test
    void anItemOfTheWrongKindIsRefused() {
        NewsletterEditionPayload payload = edition(null, items("tools", item(DEAL, 1)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.tools.items[0]: Tools of the week lists only tools");
    }

    @Test
    void aSectionHoldsNoMoreThanItsMaximum() {
        NewsletterEditionPayload payload = edition(null, items("top-pick", item(TOOL, 1), item(TOOL, 2)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.top-pick: Top pick holds at most 1 item");
    }

    @Test
    void contentOutsideTheLibraryIsRefused() {
        NewsletterEditionPayload payload = edition(null, items("tools", item(TOOL, 99)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.tools.items[0]: Add it to the library before using it in an edition");
    }

    @Test
    void contentIsListedOnceAcrossTheEdition() {
        NewsletterEditionPayload payload = edition(null,
                                                   items("top-pick", item(TOOL, 1)),
                                                   items("tools", item(TOOL, 1)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.tools.items[0]: It is already in this edition");
    }

    @Test
    void sectionsTakeOnlyWhatTheirTypeHolds() {
        NewsletterEditionPayload payload = edition(null,
                                                   new Section("intro", List.of(item(TOOL, 1)), null),
                                                   new Section("tools", null, new Copy(null, List.of(paragraph("x", null)))));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.intro: Intro holds copy and lists no items",
                                 "sections.tools: Tools of the week lists items and takes no copy");
    }

    @Test
    void anUnknownOrRepeatedSectionIsRefused() {
        NewsletterEditionPayload payload = edition(null, copy("outro", "Bye"), copy("intro", "a"), copy("intro", "b"));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.outro: Not a section of this newsletter",
                                 "sections.intro: The section is given twice");
    }

    @Test
    void copyIsHeldToItsSectionsLength() {
        NewsletterEditionPayload payload = edition(null, copy("intro", "x".repeat(1502)));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, payload, LIBRARY))
                .containsExactly("sections.intro: Cut 2 characters - Intro can be at most 1500 characters long");
    }

    @Test
    void copyHoldsNoImagesAndOnlyWebLinks() {
        Section intro = new Section("intro", null,
                                    new Copy(null, List.of(new ArticleBlock.Image(0, "A chart"),
                                                           paragraph("Click", "javascript:alert(1)"))));

        assertThat(NewsletterEditionRules.checkSave(TEMPLATE, edition(null, intro), LIBRARY))
                .containsExactly("sections.intro: Newsletter copy cannot hold images",
                                 "sections.intro: Check javascript:alert(1) - not a valid link");
    }

    @Test
    void aSubmittedEditionHasASubjectAndEveryRequiredSection() {
        NewsletterEditionPayload empty = edition(" ", copy("intro", ""), items("top-pick"));

        assertThat(NewsletterEditionRules.checkSubmit(TEMPLATE, empty))
                .containsExactly("subject: Add a subject line",
                                 "sections.intro: Write the Intro",
                                 "sections.top-pick: Add at least one item to Top pick");

        NewsletterEditionPayload complete = edition("This week in AI", copy("intro", "Hello"),
                                                    items("top-pick", item(TOOL, 1)));
        assertThat(NewsletterEditionRules.checkSubmit(TEMPLATE, complete)).isEmpty();
    }
}
