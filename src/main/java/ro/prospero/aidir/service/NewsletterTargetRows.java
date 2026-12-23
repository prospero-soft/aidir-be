package ro.prospero.aidir.service;

import org.jooq.DSLContext;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterSectionType;
import ro.prospero.aidir.data.NewsletterTargetDTO;
import ro.prospero.aidir.jooq.generated.tables.records.NewsletterTargetRecord;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_SCORE_DIMENSION;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_SCORE_WEIGHT;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_SECTION;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_TARGET;
import static ro.prospero.aidir.jooq.generated.Tables.NEWSLETTER_TARGET_KIND;

/** The newsletters, their templates and their scoring weights, all seed data. */
@Component
public class NewsletterTargetRows {

    public List<NewsletterTargetDTO> all(DSLContext ctx) {
        return ctx.selectFrom(NEWSLETTER_TARGET)
                  .orderBy(NEWSLETTER_TARGET.POSITION)
                  .fetch()
                  .stream()
                  .map(target -> toDto(ctx, target))
                  .toList();
    }

    /** 404 for a target that does not exist, since targets are addressed by the code in the path. */
    public NewsletterTargetDTO require(DSLContext ctx, String code) {
        NewsletterTargetRecord target = ctx.selectFrom(NEWSLETTER_TARGET).where(NEWSLETTER_TARGET.CODE.eq(code)).fetchOne();
        if (target == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No newsletter " + code);
        }
        return toDto(ctx, target);
    }

    /** Only the dimensions the target weighs above zero, which are the ones that count. */
    public Map<String, BigDecimal> weights(DSLContext ctx, String target) {
        return ctx.select(NEWSLETTER_SCORE_WEIGHT.DIMENSION, NEWSLETTER_SCORE_WEIGHT.WEIGHT)
                  .from(NEWSLETTER_SCORE_WEIGHT)
                  .where(NEWSLETTER_SCORE_WEIGHT.TARGET.eq(target))
                  .and(NEWSLETTER_SCORE_WEIGHT.WEIGHT.gt(BigDecimal.ZERO))
                  .fetchMap(NEWSLETTER_SCORE_WEIGHT.DIMENSION, NEWSLETTER_SCORE_WEIGHT.WEIGHT);
    }

    private static NewsletterTargetDTO toDto(DSLContext ctx, NewsletterTargetRecord target) {
        List<NewsletterContentKind> kinds =
                ctx.select(NEWSLETTER_TARGET_KIND.KIND)
                   .from(NEWSLETTER_TARGET_KIND)
                   .where(NEWSLETTER_TARGET_KIND.TARGET.eq(target.getCode()))
                   .orderBy(NEWSLETTER_TARGET_KIND.KIND)
                   .fetch(row -> NewsletterContentKind.fromWire(row.value1()));

        List<NewsletterTargetDTO.Section> sections =
                ctx.selectFrom(NEWSLETTER_SECTION)
                   .where(NEWSLETTER_SECTION.TARGET.eq(target.getCode()))
                   .orderBy(NEWSLETTER_SECTION.POSITION)
                   .fetch(row -> new NewsletterTargetDTO.Section(row.getCode(),
                                                                  row.getLabel(),
                                                                  NewsletterSectionType.fromWire(row.getSectionType()),
                                                                  row.getKind() == null ? null
                                                                          : NewsletterContentKind.fromWire(row.getKind()),
                                                                  row.getMaxItems(),
                                                                  row.getMaxCharacters(),
                                                                  row.getRequired()));

        Map<String, BigDecimal> weights =
                ctx.select(NEWSLETTER_SCORE_WEIGHT.DIMENSION, NEWSLETTER_SCORE_WEIGHT.WEIGHT)
                   .from(NEWSLETTER_SCORE_WEIGHT)
                   .where(NEWSLETTER_SCORE_WEIGHT.TARGET.eq(target.getCode()))
                   .fetchMap(NEWSLETTER_SCORE_WEIGHT.DIMENSION, NEWSLETTER_SCORE_WEIGHT.WEIGHT);
        List<NewsletterTargetDTO.Dimension> dimensions =
                ctx.selectFrom(NEWSLETTER_SCORE_DIMENSION)
                   .orderBy(NEWSLETTER_SCORE_DIMENSION.POSITION)
                   .fetch(row -> new NewsletterTargetDTO.Dimension(row.getCode(),
                                                                    row.getLabel(),
                                                                    row.getDescription(),
                                                                    weights.getOrDefault(row.getCode(), BigDecimal.ZERO)));

        return new NewsletterTargetDTO(target.getCode(), target.getLabel(), target.getDescription(), kinds, sections,
                                       dimensions);
    }
}
