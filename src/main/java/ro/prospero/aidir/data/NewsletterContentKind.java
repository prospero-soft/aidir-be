package ro.prospero.aidir.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** The {@code newsletter_content_kind} vocabulary: what a newsletter can feature from the site. */
public enum NewsletterContentKind {
    TOOL("tool"),
    ARTICLE("article"),
    DEAL("deal");

    private final String wire;
    NewsletterContentKind(String wire) { this.wire = wire; }

    @JsonValue public String wire() { return wire; }

    @JsonCreator
    public static NewsletterContentKind fromWire(String v) {
        for (NewsletterContentKind k : values()) if (k.wire.equals(v)) return k;
        throw new IllegalArgumentException("Unknown newsletter content kind: " + v);
    }
}
