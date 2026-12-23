package ro.prospero.aidir.service;

import ro.prospero.aidir.data.NewsletterContentKind;

/** A tool, article or deal, by the {@code (kind, content_id)} pair the newsletter tables join on. */
public record NewsletterContentKey(NewsletterContentKind kind, long id) {
}
