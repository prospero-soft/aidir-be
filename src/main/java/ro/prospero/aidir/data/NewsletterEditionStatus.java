package ro.prospero.aidir.data;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

/** The {@code newsletter_edition_status} vocabulary. Only a draft, or one sent back for changes, can be edited. */
public enum NewsletterEditionStatus {
    DRAFT("draft"),
    IN_REVIEW("in_review"),
    CHANGES_REQUESTED("changes_requested"),
    APPROVED("approved"),
    SENT("sent");

    private final String wire;
    NewsletterEditionStatus(String wire) { this.wire = wire; }

    @JsonValue public String wire() { return wire; }

    public boolean editable() {
        return this == DRAFT || this == CHANGES_REQUESTED;
    }

    @JsonCreator
    public static NewsletterEditionStatus fromWire(String v) {
        for (NewsletterEditionStatus s : values()) if (s.wire.equals(v)) return s;
        throw new IllegalArgumentException("Unknown newsletter edition status: " + v);
    }
}
