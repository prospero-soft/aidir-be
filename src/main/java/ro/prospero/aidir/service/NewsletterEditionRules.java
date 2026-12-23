package ro.prospero.aidir.service;

import ro.prospero.aidir.data.ArticleBlock;
import ro.prospero.aidir.data.NewsletterEditionPayload;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO.Section;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What a target's template asks of an edition, beyond what Bean Validation checks of the payload. Saving only
 * keeps an edition inside its template; being complete is checked when it is submitted, so a draft can be
 * saved half-done.
 *
 * <p>Each violation reads {@code <field>: <message>}, the field being {@code sections.<code>} or one of its
 * items, so the composer can point at it.
 */
public final class NewsletterEditionRules {
    private NewsletterEditionRules() {
    }

    /**
     * @param allowed the content the edition may list: the target's library, and what the edition already listed,
     *                so an item removed from the library since does not block saving the rest
     */
    public static List<String> checkSave(List<Section> sections, NewsletterEditionPayload payload,
                                         Set<NewsletterContentKey> allowed) {
        Map<String, Section> byCode = sections.stream()
                                              .collect(Collectors.toMap(Section::code, Function.identity()));
        List<String> violations = new ArrayList<>();
        Set<String> seenSections = new HashSet<>();
        Set<NewsletterContentKey> seenContent = new HashSet<>();

        for (NewsletterEditionPayload.Section given : payload.sections()) {
            String field = "sections." + given.code();
            Section section = byCode.get(given.code());
            if (section == null) {
                violations.add(field + ": Not a section of this newsletter");
                continue;
            }
            if (!seenSections.add(given.code())) {
                violations.add(field + ": The section is given twice");
                continue;
            }

            List<NewsletterEditionPayload.Item> items = given.items() == null ? List.of() : given.items();
            if (section.type() == NewsletterSectionType.CONTENT) {
                if (given.copy() != null) {
                    violations.add(field + ": " + section.label() + " lists items and takes no copy");
                }
                if (items.size() > section.maxItems()) {
                    violations.add(field + ": " + section.label() + " holds at most "
                                   + plural(section.maxItems(), "item"));
                }
                for (int i = 0; i < items.size(); i++) {
                    NewsletterEditionPayload.Item item = items.get(i);
                    String itemField = field + ".items[" + i + "]";
                    NewsletterContentKey key = new NewsletterContentKey(item.kind(), item.contentId());
                    if (item.kind() != section.kind()) {
                        violations.add(itemField + ": " + section.label() + " lists only "
                                       + section.kind().wire() + "s");
                    } else if (!allowed.contains(key)) {
                        violations.add(itemField + ": Add it to the library before using it in an edition");
                    } else if (!seenContent.add(key)) {
                        violations.add(itemField + ": It is already in this edition");
                    }
                }
            } else {
                if (!items.isEmpty()) {
                    violations.add(field + ": " + section.label() + " holds copy and lists no items");
                }
                if (given.copy() != null) {
                    violations.addAll(checkCopy(field, section, given.copy().body()));
                }
            }
        }
        return violations;
    }

    /** An edition goes to review with a subject and every required section filled. */
    public static List<String> checkSubmit(List<Section> sections, NewsletterEditionPayload edition) {
        Map<String, NewsletterEditionPayload.Section> given =
                edition.sections().stream()
                       .collect(Collectors.toMap(NewsletterEditionPayload.Section::code, Function.identity()));
        List<String> violations = new ArrayList<>();
        if (edition.subject() == null || edition.subject().isBlank()) {
            violations.add("subject: Add a subject line");
        }
        for (Section section : sections) {
            if (!section.required()) {
                continue;
            }
            NewsletterEditionPayload.Section filled = given.get(section.code());
            String field = "sections." + section.code();
            if (section.type() == NewsletterSectionType.CONTENT) {
                if (filled == null || filled.items() == null || filled.items().isEmpty()) {
                    violations.add(field + ": Add at least one item to " + section.label());
                }
            } else if (filled == null || filled.copy() == null || filled.copy().body().isEmpty()) {
                violations.add(field + ": Write the " + section.label());
            }
        }
        return violations;
    }

    private static List<String> checkCopy(String field, Section section, List<ArticleBlock> body) {
        List<String> violations = new ArrayList<>();
        if (body.stream().anyMatch(ArticleBlock.Image.class::isInstance)) {
            violations.add(field + ": Newsletter copy cannot hold images");
        }
        int excess = ArticleBodyRules.characterCount(body) - section.maxCharacters();
        if (excess > 0) {
            violations.add(field + ": Cut " + plural(excess, "character") + " - " + section.label()
                           + " can be at most " + section.maxCharacters() + " characters long");
        }
        List<String> broken = ArticleBodyRules.bodyLinks(body).stream()
                                              .filter(link -> !ArticleBodyRules.isHttpUrl(link))
                                              .toList();
        if (!broken.isEmpty()) {
            violations.add(field + ": Check " + String.join(", ", broken) + " - not a valid link");
        }
        return violations;
    }

    private static String plural(int n, String word) {
        return n + " " + word + (n == 1 ? "" : "s");
    }
}
