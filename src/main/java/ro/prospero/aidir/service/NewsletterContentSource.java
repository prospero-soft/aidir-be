package ro.prospero.aidir.service;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Table;
import org.jooq.impl.DSL;
import ro.prospero.aidir.data.NewsletterContentDTO;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterSourceQuery;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * One kind of content a newsletter can feature, described by its own table. Everything the newsletter code
 * knows about tools, articles or deals is in an implementation of this, so a new module brings one more and
 * the picker, the library, the composer and the renderer take it as they are. The picker's query is written once,
 * in {@link NewsletterContentSources}, from what this describes.
 */
public interface NewsletterContentSource {

    NewsletterContentKind kind();

    Table<?> table();

    Field<Long> id();

    Field<String> title();

    /** When the content went live on the site, which "new on the site" and the date sorts go by. */
    Field<OffsetDateTime> date();

    /** True of the content that can be picked now. */
    Condition pickable();

    /** True of the content whose text contains {@code query}. */
    Condition text(String query);

    List<NewsletterFacet> facets();

    /** What the request asks of this kind beyond its facets; nothing for most. */
    default Condition extra(NewsletterSourceQuery query) {
        return DSL.noCondition();
    }

    /** Whatever exists of {@code ids}, picked or not; {@link NewsletterContentDTO#available()} says which. */
    Map<Long, NewsletterContentDTO> resolve(DSLContext ctx, Collection<Long> ids);

    /** Up to {@code limit} of the content that can be picked now, at random. Meant for development. */
    default List<Long> devPick(DSLContext ctx, int limit) {
        return ctx.select(id()).from(table()).where(pickable()).orderBy(DSL.rand()).limit(limit).fetch(id());
    }
}
