package ro.prospero.aidir.service;

import org.junit.jupiter.api.Test;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;
import ro.prospero.aidir.data.ArticleBlock;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterEditionDTO;
import ro.prospero.aidir.data.NewsletterEditionStatus;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/** The templates themselves, run through Thymeleaf as the application configures it. */
class NewsletterRendererTest {
    private static final NewsletterRenderer RENDERER = new NewsletterRenderer(engine(), "https://aidir.example/");

    private static SpringTemplateEngine engine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private static NewsletterTargetDTO target(String code) {
        return new NewsletterTargetDTO(code, "AI Tools", "Tools worth knowing", List.of(NewsletterContentKind.TOOL),
                                       List.of(new NewsletterTargetDTO.Section("intro", "Intro", NewsletterSectionType.EDITORIAL,
                                                                               null, null, 1500, true),
                                               new NewsletterTargetDTO.Section("tools", "Tools of the week",
                                                                               NewsletterSectionType.CONTENT,
                                                                               NewsletterContentKind.TOOL, 8, null, false),
                                               new NewsletterTargetDTO.Section("closing", "Closing note",
                                                                               NewsletterSectionType.EDITORIAL,
                                                                               null, null, 1000, false)),
                                       List.of());
    }

    private static NewsletterEditionDTO edition(Integer issueNumber) {
        NewsletterContentDTO tool = new NewsletterContentDTO(NewsletterContentKind.TOOL, 5, "Scribe <AI>", "Writes for you",
                                                             "/media/logos/scribe.png", "/tool/5", List.of("Writing"),
                                                             Map.of(), null, null, null, true);
        NewsletterEditionDTO.Item item = new NewsletterEditionDTO.Item(NewsletterContentKind.TOOL, 5, tool, null,
                                                                       "Our pick this week", null, null, true, List.of());
        NewsletterEditionDTO.Copy intro = new NewsletterEditionDTO.Copy(
                "Hello, readers",
                List.of(new ArticleBlock.Paragraph(List.of(new ArticleBlock.Inline("Welcome back.", null, false, false)))));
        return new NewsletterEditionDTO(1, "ai-tools", NewsletterEditionStatus.APPROVED, "Week 1", "This week in AI",
                                        "Five tools", LocalDate.of(2027, 1, 4), issueNumber, null,
                                        null, null, null, null, null, null, null, null, null,
                                        List.of(new NewsletterEditionDTO.Section("intro", List.of(), intro),
                                                new NewsletterEditionDTO.Section("tools", List.of(item), null),
                                                new NewsletterEditionDTO.Section("closing", List.of(), null)));
    }

    @Test
    void anEditionRendersItsSectionsInOrderWithAbsoluteLinks() {
        String html = RENDERER.render(target("ai-tools"), edition(12));

        assertThat(html).contains("<title>This week in AI</title>")
                        .contains("AI Tools · Issue 12")
                        .contains("New and notable AI tools")
                        .contains("Hello, readers")
                        .contains("Welcome back.")
                        .contains("Tools of the week")
                        .contains("Scribe &lt;AI&gt;")
                        .contains("Our pick this week")
                        .contains("href=\"https://aidir.example/tool/5\"")
                        .contains("src=\"https://aidir.example/media/logos/scribe.png\"")
                        .contains("View the tool →")
                        .doesNotContain("Closing note");
        assertThat(html.indexOf("Hello, readers")).isLessThan(html.indexOf("Tools of the week"));
    }

    @Test
    void aTargetWithoutATemplateOfItsOwnRendersWithTheDefault() {
        String html = RENDERER.render(target("ai-courses"), edition(null));

        assertThat(html).contains("Tools worth knowing").contains("Scribe &lt;AI&gt;").doesNotContain("Issue");
    }

    @Test
    void aDealGoesOutWithItsOfferBesideItsCategoryAndWhatItSavesUntilWhen() {
        NewsletterTargetDTO deals = new NewsletterTargetDTO("ai-deals", "AI Deals", "Deals", List.of(NewsletterContentKind.DEAL),
                                                            List.of(new NewsletterTargetDTO.Section("deals", "More deals",
                                                                                                    NewsletterSectionType.CONTENT,
                                                                                                    NewsletterContentKind.DEAL,
                                                                                                    10, null, false)),
                                                            List.of());
        NewsletterContentDTO deal = new NewsletterContentDTO(NewsletterContentKind.DEAL, 9, "Murf AI Pro", "Voices", null,
                                                             "https://murf.example/deal", List.of("Audio, Voice & Music"),
                                                             Map.of("offers", List.of("40% OFF for 6 months"),
                                                                    "savings", List.of("Save €120"),
                                                                    "dealLabels", List.of("Members Only")), null,
                                                             LocalDate.of(2027, 1, 1), LocalDate.of(2027, 1, 31), true);
        NewsletterEditionDTO edition = new NewsletterEditionDTO(
                2, "ai-deals", NewsletterEditionStatus.APPROVED, "Deals 1", "Deals", null, null, null, null,
                null, null, null, null, null, null, null, null, null,
                List.of(new NewsletterEditionDTO.Section("deals",
                                                         List.of(new NewsletterEditionDTO.Item(NewsletterContentKind.DEAL, 9, deal,
                                                                                               null, null, null, null, true,
                                                                                               List.of())),
                                                         null)));

        String html = RENDERER.render(deals, edition);

        assertThat(html.indexOf("Audio, Voice &amp; Music")).isGreaterThan(0).isLessThan(html.indexOf("40% OFF for 6 months"));
        assertThat(html.indexOf("40% OFF for 6 months")).isLessThan(html.indexOf("Members Only"));
        assertThat(html).contains("Save €120 · Until 31 January 2027").contains("href=\"https://murf.example/deal\"");
    }
}
