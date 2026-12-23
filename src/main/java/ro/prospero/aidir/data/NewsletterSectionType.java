package ro.prospero.aidir.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** The {@code newsletter_section_type} vocabulary: a section lists library items, or holds the editor's own copy. */
public enum NewsletterSectionType {
    CONTENT("content"),
    EDITORIAL("editorial");

    private final String wire;
    NewsletterSectionType(String wire) { this.wire = wire; }

    @JsonValue public String wire() { return wire; }

    @JsonCreator
    public static NewsletterSectionType fromWire(String v) {
        for (NewsletterSectionType t : values()) if (t.wire.equals(v)) return t;
        throw new IllegalArgumentException("Unknown newsletter section type: " + v);
    }
}
