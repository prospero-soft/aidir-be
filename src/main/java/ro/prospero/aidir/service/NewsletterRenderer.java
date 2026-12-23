package ro.prospero.aidir.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.thymeleaf.ITemplateEngine;
import org.thymeleaf.context.Context;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterEditionDTO;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * An edition as the email it becomes. A target is rendered with {@code templates/newsletter/<target>.html}
 * when it has one and with {@code default.html} when it does not, so a new target renders before anyone
 * designs for it. Every template lays out the same sections through {@code fragments.html}.
 *
 * <p>Sections render in their template order, and one with nothing in it is left out. Links and images are made
 * absolute against {@code aidir.public-site-url}, since an email has no page to resolve them against.
 */
@Component
public class NewsletterRenderer {
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH);

    private final ITemplateEngine templateEngine;
    private final String siteUrl;

    public NewsletterRenderer(ITemplateEngine templateEngine, @Value("${aidir.public-site-url}") String siteUrl) {
        this.templateEngine = templateEngine;
        this.siteUrl = siteUrl.endsWith("/") ? siteUrl.substring(0, siteUrl.length() - 1) : siteUrl;
    }

    public record ItemView(String title, String blurb, String imageUrl, String link, List<String> labels, String note,
                           String cta) {
    }

    /** {@code copyHtml} is set for an editorial section, {@code items} for a content one. */
    public record SectionView(String heading, List<ItemView> items, String copyHtml) {
    }

    public String render(NewsletterTargetDTO target, NewsletterEditionDTO edition) {
        Map<String, NewsletterEditionDTO.Section> filled =
                edition.sections().stream()
                       .collect(Collectors.toMap(NewsletterEditionDTO.Section::code, Function.identity()));
        List<SectionView> sections = new ArrayList<>();
        for (NewsletterTargetDTO.Section section : target.sections()) {
            NewsletterEditionDTO.Section given = filled.get(section.code());
            if (given == null) {
                continue;
            }
            if (section.type() == NewsletterSectionType.EDITORIAL) {
                NewsletterEditionDTO.Copy copy = given.copy();
                if (copy != null && !copy.body().isEmpty()) {
                    sections.add(new SectionView(copy.headingOverride() == null ? section.label() : copy.headingOverride(),
                                                 List.of(),
                                                 NewsletterCopyHtml.toHtml(copy.body())));
                }
            } else {
                List<ItemView> items = given.items().stream()
                                            .filter(item -> item.content() != null)
                                            .map(this::itemView)
                                            .toList();
                if (!items.isEmpty()) {
                    sections.add(new SectionView(section.label(), items, null));
                }
            }
        }

        Context context = new Context(Locale.ENGLISH);
        context.setVariable("subject", edition.subject() == null ? edition.title() : edition.subject());
        context.setVariable("preheader", edition.preheader());
        context.setVariable("masthead", edition.issueNumber() == null ? target.label()
                : target.label() + " · Issue " + edition.issueNumber());
        context.setVariable("targetLabel", target.label());
        context.setVariable("targetDescription", target.description());
        context.setVariable("sections", sections);
        context.setVariable("siteUrl", siteUrl);
        return templateEngine.process(templateOf(target.code()), context);
    }

    private ItemView itemView(NewsletterEditionDTO.Item item) {
        NewsletterContentDTO content = item.content();
        return new ItemView(item.headlineOverride() == null ? content.title() : item.headlineOverride(),
                            item.blurbOverride() == null ? content.subtitle() : item.blurbOverride(),
                            absolute(content.imageUrl()),
                            absolute(content.link()),
                            labels(content),
                            note(content),
                            switch (content.kind()) {
                                case TOOL -> "View the tool →";
                                case ARTICLE -> "Read the article →";
                                case DEAL -> "Get the deal →";
                            });
    }

    /** A deal's offer, "55% OFF for 12 months", is what sells it, so it goes out beside its category and labels. */
    private static List<String> labels(NewsletterContentDTO content) {
        List<String> labels = new ArrayList<>(content.labels());
        labels.addAll(content.attributes().getOrDefault("offers", List.of()));
        labels.addAll(content.attributes().getOrDefault("dealLabels", List.of()));
        return labels;
    }

    /** For a deal, what its offer saves and until when it runs: "Save €714.45 · Until 31 January 2027". */
    private static String note(NewsletterContentDTO content) {
        if (content.kind() != NewsletterContentKind.DEAL) {
            return null;
        }
        List<String> parts = new ArrayList<>(content.attributes().getOrDefault("savings", List.of()));
        if (content.liveTo() != null) {
            parts.add("Until " + DAY.format(content.liveTo()));
        }
        return parts.isEmpty() ? null : String.join(" · ", parts);
    }

    private String absolute(String url) {
        if (url == null || url.startsWith("http://") || url.startsWith("https://")) {
            return url;
        }
        return siteUrl + (url.startsWith("/") ? url : "/" + url);
    }

    private static String templateOf(String target) {
        return new ClassPathResource("templates/newsletter/" + target + ".html").exists()
                ? "newsletter/" + target : "newsletter/default";
    }

    static String day(LocalDate date) {
        return DAY.format(date);
    }
}
