package ro.prospero.aidir.data;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * One row of the directory. Deliberately fatter than {@link ToolSearchHit}: the browse page renders a card
 * per result, and hydrating each one from {@code /api/tool/details/{id}} would be a request per row.
 *
 * <p>{@code logoUrl} is already prefixed with the uploads public base path, so it addresses the file as-is
 * and the front end never has to know where media is mounted. It is null when the vendor uploaded no logo.
 *
 * <p>{@code sponsored} is the label of a row a tool promotion put there, and null on an organic row. A
 * promoted row carries the promotion's headline and short description in place of the listing's.
 */
public record ToolCardDTO(Long id,
                          String name,
                          String shortDescription,
                          String url,
                          List<String> pricingModels,
                          List<String> categories,
                          List<String> tags,
                          String logoUrl,
                          OffsetDateTime approvedAt,
                          String sponsored) {
}
