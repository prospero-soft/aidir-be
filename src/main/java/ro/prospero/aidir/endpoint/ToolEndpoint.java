package ro.prospero.aidir.endpoint;


import lombok.AllArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import ro.prospero.aidir.data.PromotedToolsDTO;
import ro.prospero.aidir.data.ToolBrowseQuery;
import ro.prospero.aidir.data.ToolDetailsDTO;
import ro.prospero.aidir.data.ToolPage;
import ro.prospero.aidir.data.ToolSort;
import ro.prospero.aidir.service.PublicToolPromotionService;
import ro.prospero.aidir.service.ToolBrowseService;
import ro.prospero.aidir.service.ToolDetailsService;

@RestController
@AllArgsConstructor
@RequestMapping("api/tool")
public class ToolEndpoint {
    private ToolDetailsService toolDetailsService;
    private ToolBrowseService toolBrowseService;
    private PublicToolPromotionService toolPromotionService;

    /**
     * Today's tool slots outside the directory: the homepage's directory preview and the tool pages' Featured
     * Tools, each led by its promotions and filled up with the newest listings.
     *
     * @param exclude the tool whose page is asking, which is never featured on itself
     */
    @GetMapping("promoted")
    @ResponseBody
    public PromotedToolsDTO promoted(@RequestParam(required = false) Long exclude) {
        return toolPromotionService.promoted(exclude);
    }

    /**
     * The directory. Every parameter is optional, and with none of them this is the front page of the
     * catalogue: browsing is the default, searching and filtering are what narrow it.
     *
     * <p>Each {@link ro.prospero.aidir.data.ToolFilter} is a repeating parameter. They are read from the raw
     * map because binding one to a {@code List} splits a single value on commas, and category names have them.
     */
    @GetMapping("browse")
    @ResponseBody
    public ToolPage browse(@RequestParam(required = false) String query,
                           @RequestParam MultiValueMap<String, String> params,
                           @RequestParam(required = false) ToolSort sort,
                           @RequestParam(required = false) Integer page,
                           @RequestParam(required = false) Integer size) {
        return toolBrowseService.browse(ToolBrowseQuery.of(query, params, sort, page, size));
    }

    /** One listing, whole: the card the directory showed plus the features, plans, media and alternatives. */
    @GetMapping("details/{id}")
    @ResponseBody
    public ToolDetailsDTO getOne(@PathVariable Long id) {
        return toolDetailsService.find(id)
                                 .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                                                                                "No tool with id " + id));
    }

}
