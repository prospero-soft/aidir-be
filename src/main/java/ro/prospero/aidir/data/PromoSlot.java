package ro.prospero.aidir.data;

import java.util.Comparator;

/**
 * The {@code promo_slot} codes: places on the site with room for a number of promotions a day. How many,
 * and in how many shares a position is sold, is in the table and its calendar, {@code promo_slot_day},
 * rather than mirrored here.
 *
 * <p>{@code noun} names the slot in messages to the vendor, after "the" has been decided for it.
 */
public enum PromoSlot {
    PROMO_BAR("promo-bar", ScopeKind.NONE, SubjectKind.DEAL, "the top banner"),
    HOME_FEATURED_DEALS("home-featured-deals", ScopeKind.NONE, SubjectKind.DEAL, "the homepage's Featured Deals"),
    DEALS_SPOTLIGHT("deals-spotlight", ScopeKind.NONE, SubjectKind.DEAL, "the Deal Spotlight"),
    DEALS_TOP_CATEGORY("deals-top-category", ScopeKind.CATEGORY, SubjectKind.DEAL, "the top of this category"),
    HOME_DIRECTORY("home-directory", ScopeKind.NONE, SubjectKind.TOOL, "the homepage's tool directory"),
    TOOL_FEATURED("tool-featured", ScopeKind.NONE, SubjectKind.TOOL, "the tool pages' Featured Tools"),
    BROWSE_SPONSORED("browse-sponsored", ScopeKind.NONE, SubjectKind.TOOL, "the directory's sponsored results"),
    BROWSE_TOP_CATEGORY("browse-top-category", ScopeKind.CATEGORY, SubjectKind.TOOL,
                        "the top of this category's results"),
    TOOL_SPOTLIGHT("tool-spotlight", ScopeKind.NONE, SubjectKind.TOOL, "the Tool Spotlight");

    /** Slots' days are locked in this order, so two writers that lock several never wait on each other in a cycle. */
    public static final Comparator<PromoSlot> LOCK_ORDER = Comparator.comparing(PromoSlot::code);

    /** {@code promo_scope_kind}: what splits a slot into calendars of its own. */
    public enum ScopeKind { NONE, CATEGORY }

    /** {@code promo_subject_kind}: the pool a slot is sold from. */
    public enum SubjectKind { DEAL, TOOL }

    private final String code;
    private final ScopeKind scopeKind;
    private final SubjectKind subjectKind;
    private final String noun;

    PromoSlot(String code, ScopeKind scopeKind, SubjectKind subjectKind, String noun) {
        this.code = code;
        this.scopeKind = scopeKind;
        this.subjectKind = subjectKind;
        this.noun = noun;
    }

    public String code() { return code; }

    public ScopeKind scopeKind() { return scopeKind; }

    public SubjectKind subjectKind() { return subjectKind; }

    public String noun() { return noun; }

    /** @param category the buyer's category; only read by a slot split by category, which needs one */
    public String scopeOf(String category) {
        return switch (scopeKind) {
            case NONE -> "";
            case CATEGORY -> {
                if (category == null || category.isBlank()) {
                    throw new IllegalArgumentException(code + " needs a category");
                }
                yield category;
            }
        };
    }

    public static PromoSlot fromCode(String code) {
        for (PromoSlot slot : values()) if (slot.code.equals(code)) return slot;
        throw new IllegalArgumentException("Unknown promo slot: " + code);
    }
}
