package ro.prospero.aidir.data;

import java.util.List;

/**
 * Today's tool slots outside the directory's results: the homepage directory preview, the tool pages' Featured
 * Tools and the Tool Spotlight beside the homepage's and the directory's search. The first two start with the
 * promotions booked into them, marked by {@link ToolCardDTO#sponsored()}, and are filled up with the newest
 * listings; the spotlight holds its promotions only, and is empty while none is booked. Mirrors PromotedTools in
 * aidir-fe (src/types/toolCard.ts).
 */
public record PromotedToolsDTO(List<ToolCardDTO> homeDirectory, List<ToolCardDTO> featuredTools,
                               List<ToolCardDTO> spotlight) {
}
