package ro.prospero.aidir.service;

import org.springframework.stereotype.Component;
import ro.prospero.aidir.data.JsonbArrays;
import ro.prospero.aidir.data.ToolCardDTO;
import ro.prospero.aidir.jooq.generated.tables.records.ToolRecord;

import java.util.List;
import java.util.Map;

/** Builds directory cards out of tool rows, for the directory itself and for the alternatives strip on a details page. */
@Component
public class ToolCards {

    private final ToolService toolService;

    public ToolCards(ToolService toolService) {
        this.toolService = toolService;
    }

    /**
     * What a tool promotion puts on its tool's card: its label, and its copy where it wrote any. Null copy
     * leaves the listing's.
     */
    public record Promotion(String label, String headline, String shortDescription) {
    }

    public List<ToolCardDTO> toCards(List<ToolRecord> rows) {
        return toCards(rows, Map.of());
    }

    /**
     * Logos are read for the whole set in one query, not one per row.
     *
     * @param promotions by tool id, for the rows a promotion put there
     */
    public List<ToolCardDTO> toCards(List<ToolRecord> rows, Map<Long, Promotion> promotions) {
        List<Long> ids = rows.stream().map(ToolRecord::getId).toList();
        Map<Long, String> logoUrls = toolService.findLogoUrls(ids);

        return rows.stream()
                   .map(row -> {
                       Promotion promotion = promotions.get(row.getId());
                       return new ToolCardDTO(row.getId(),
                                              promotion == null || promotion.headline() == null
                                                      ? row.getName() : promotion.headline(),
                                              promotion == null || promotion.shortDescription() == null
                                                      ? row.getShortDescription() : promotion.shortDescription(),
                                              row.getUrl(),
                                              JsonbArrays.readStringArray(row.getPricingModels()),
                                              JsonbArrays.readStringArray(row.getCategories()),
                                              JsonbArrays.readStringArray(row.getTags()),
                                              logoUrls.get(row.getId()),
                                              row.getApprovedAt(),
                                              promotion == null ? null : promotion.label());
                   })
                   .toList();
    }
}
