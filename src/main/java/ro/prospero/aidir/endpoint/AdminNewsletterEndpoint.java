package ro.prospero.aidir.endpoint;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ro.prospero.aidir.data.NewsletterBulkAddResult;
import ro.prospero.aidir.data.NewsletterCandidateBulkPayload;
import ro.prospero.aidir.data.NewsletterCandidateDTO;
import ro.prospero.aidir.data.NewsletterCandidatePage;
import ro.prospero.aidir.data.NewsletterCandidatePayload;
import ro.prospero.aidir.data.NewsletterCandidateQuery;
import ro.prospero.aidir.data.NewsletterCandidateSort;
import ro.prospero.aidir.data.NewsletterCandidateUpdateRequest;
import ro.prospero.aidir.data.NewsletterContentKind;
import ro.prospero.aidir.data.NewsletterDealWindow;
import ro.prospero.aidir.data.NewsletterFeatureScope;
import ro.prospero.aidir.data.NewsletterFeaturedFilter;
import ro.prospero.aidir.data.NewsletterSourcePage;
import ro.prospero.aidir.data.NewsletterSourceQuery;
import ro.prospero.aidir.data.NewsletterSourceSort;
import ro.prospero.aidir.data.NewsletterTargetDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.security.AccountPrincipal;
import ro.prospero.aidir.service.NewsletterCurationService;

import java.util.List;
import java.util.Set;

import static ro.prospero.aidir.endpoint.AdminPrincipals.adminId;

/**
 * The newsletters and their libraries: picking content from the site for a newsletter and scoring it. Admin only,
 * which SecurityConfig enforces for everything under {@code /api/admin}.
 */
@RestController
@RequestMapping(path = "api/admin/newsletter", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminNewsletterEndpoint {
    private final NewsletterCurationService curationService;
    private final Validator validator;

    public AdminNewsletterEndpoint(NewsletterCurationService curationService, Validator validator) {
        this.curationService = curationService;
        this.validator = validator;
    }

    @GetMapping("targets")
    public List<NewsletterTargetDTO> targets() {
        return curationService.targets();
    }

    /**
     * The content of one kind that can be picked for the target, for the library's picker. Every parameter not
     * named here is a facet selection, repeated for several values, as the directory's browse takes them.
     */
    @GetMapping("targets/{target}/sources")
    public NewsletterSourcePage sources(@PathVariable String target,
                                        @RequestParam NewsletterContentKind kind,
                                        @RequestParam(required = false) String q,
                                        @RequestParam MultiValueMap<String, String> params,
                                        @RequestParam(name = "new", required = false) Integer newWithinDays,
                                        @RequestParam(required = false) NewsletterSourceSort sort,
                                        @RequestParam(required = false) Boolean hideInLibrary,
                                        @RequestParam(required = false) Integer restDays,
                                        @RequestParam(name = "window", required = false) NewsletterDealWindow dealWindow,
                                        @RequestParam(required = false) Integer minDiscount,
                                        @RequestParam(required = false) Integer page,
                                        @RequestParam(required = false) Integer size) {
        return curationService.sources(target, NewsletterSourceQuery.of(kind, q, params, newWithinDays, sort, hideInLibrary,
                                                                        restDays, dealWindow, minDiscount, page, size));
    }

    @GetMapping("targets/{target}/candidates")
    public NewsletterCandidatePage candidates(@PathVariable String target,
                                              @RequestParam(required = false) NewsletterContentKind kind,
                                              @RequestParam(required = false) String q,
                                              @RequestParam(required = false) NewsletterFeaturedFilter featured,
                                              @RequestParam(required = false) Integer restDays,
                                              @RequestParam(required = false) NewsletterFeatureScope scope,
                                              @RequestParam(required = false) Boolean hidePlanned,
                                              @RequestParam(required = false) Integer minScore,
                                              @RequestParam(required = false) NewsletterCandidateSort sort,
                                              @RequestParam(required = false) Integer page,
                                              @RequestParam(required = false) Integer size) {
        return curationService.candidates(target, NewsletterCandidateQuery.of(kind, q, featured, restDays, scope,
                                                                              hidePlanned, minScore, sort, page, size));
    }

    @PostMapping(path = "targets/{target}/candidates", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public NewsletterCandidateDTO addCandidate(@AuthenticationPrincipal AccountPrincipal principal,
                                               @PathVariable String target,
                                               @RequestBody NewsletterCandidatePayload body) {
        Set<ConstraintViolation<NewsletterCandidatePayload>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the candidate failed.", violations);
        }
        return curationService.add(adminId(principal), target, body);
    }

    /** Several items of one kind with the same scores; the answer says which were skipped and why. */
    @PostMapping(path = "targets/{target}/candidates/bulk", consumes = MediaType.APPLICATION_JSON_VALUE)
    public NewsletterBulkAddResult addCandidates(@AuthenticationPrincipal AccountPrincipal principal,
                                                 @PathVariable String target,
                                                 @RequestBody NewsletterCandidateBulkPayload body) {
        Set<ConstraintViolation<NewsletterCandidateBulkPayload>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the candidates failed.", violations);
        }
        return curationService.addAll(adminId(principal), target, body);
    }

    @PutMapping(path = "candidates/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public NewsletterCandidateDTO updateCandidate(@PathVariable long id,
                                                  @RequestBody NewsletterCandidateUpdateRequest body) {
        Set<ConstraintViolation<NewsletterCandidateUpdateRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the scores failed.", violations);
        }
        return curationService.update(id, body);
    }

    @DeleteMapping("candidates/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void removeCandidate(@PathVariable long id) {
        curationService.remove(id);
    }

    /** Up to {@code perKind} random pickable items of each kind the target features, randomly scored. */
    @PostMapping("targets/{target}/devFillLibrary")
    public int devFillLibrary(@AuthenticationPrincipal AccountPrincipal principal,
                           @PathVariable String target,
                           @RequestParam(defaultValue = "10") int perKind) {
        return curationService.devFillLibrary(adminId(principal), target, Math.clamp(perKind, 1, 50));
    }
}
