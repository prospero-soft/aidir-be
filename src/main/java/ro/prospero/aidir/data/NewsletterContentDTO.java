package ro.prospero.aidir.data;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * A tool, article or deal as the newsletter screens show it, whatever its kind. {@code imageUrl} and
 * {@code link} are as the site addresses them, relative unless the link leaves the site, as a deal's does.
 * {@code date} is when it went live; {@code liveFrom} and {@code liveTo} are a deal's running dates and null
 * for the other kinds. {@code available} is false once the content could no longer be picked: a tool pulled
 * from the directory, a deal that has ended. {@code attributes} are further lists worth seeing when picking,
 * by name: a tool's {@code tags} and {@code integrations}; a deal's {@code offers} in words ("55% OFF for 12
 * months", see {@link ro.prospero.aidir.service.DealOfferText}), what they save ({@code savings}: "Save €714.45")
 * and its {@code dealLabels} ("Members Only"); empty for articles. {@code labels} are the content's categories, or
 * an article's topics.
 */
public record NewsletterContentDTO(NewsletterContentKind kind,
                                   long id,
                                   String title,
                                   String subtitle,
                                   String imageUrl,
                                   String link,
                                   List<String> labels,
                                   Map<String, List<String>> attributes,
                                   OffsetDateTime date,
                                   LocalDate liveFrom,
                                   LocalDate liveTo,
                                   boolean available) {
}
