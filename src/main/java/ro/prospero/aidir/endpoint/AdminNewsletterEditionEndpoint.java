package ro.prospero.aidir.endpoint;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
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
import ro.prospero.aidir.data.NewsletterEditionCreateRequest;
import ro.prospero.aidir.data.NewsletterEditionDTO;
import ro.prospero.aidir.data.NewsletterEditionPayload;
import ro.prospero.aidir.data.NewsletterEditionStatus;
import ro.prospero.aidir.data.NewsletterEditionSummaryDTO;
import ro.prospero.aidir.data.ReviewNoteRequest;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.security.AccountPrincipal;
import ro.prospero.aidir.service.NewsletterEditionService;

import java.util.List;
import java.util.Set;

import static ro.prospero.aidir.endpoint.AdminPrincipals.adminId;

/**
 * Newsletter editions: composing them, the review queue, and marking them sent. Admin only, which
 * SecurityConfig enforces for everything under {@code /api/admin}.
 */
@RestController
@RequestMapping(path = "api/admin/newsletter/editions", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminNewsletterEditionEndpoint {
    private final NewsletterEditionService editionService;
    private final Validator validator;

    public AdminNewsletterEditionEndpoint(NewsletterEditionService editionService, Validator validator) {
        this.editionService = editionService;
        this.validator = validator;
    }

    @GetMapping
    public List<NewsletterEditionSummaryDTO> list(@RequestParam(required = false) String target,
                                                  @RequestParam(required = false) NewsletterEditionStatus status) {
        return editionService.list(target, status);
    }

    @GetMapping("review-queue")
    public List<NewsletterEditionSummaryDTO> reviewQueue() {
        return editionService.reviewQueue();
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public NewsletterEditionDTO create(@AuthenticationPrincipal AccountPrincipal principal,
                                       @RequestBody NewsletterEditionCreateRequest body) {
        Set<ConstraintViolation<NewsletterEditionCreateRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the edition failed.", violations);
        }
        return editionService.create(adminId(principal), body);
    }

    @GetMapping("{id}")
    public NewsletterEditionDTO get(@PathVariable long id) {
        return editionService.get(id);
    }

    @PutMapping(path = "{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public NewsletterEditionDTO save(@PathVariable long id, @RequestBody NewsletterEditionPayload body) {
        Set<ConstraintViolation<NewsletterEditionPayload>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the edition failed.", violations);
        }
        return editionService.save(id, body);
    }

    @DeleteMapping("{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable long id) {
        editionService.delete(id);
    }

    /** The email the edition renders to, which the composer and the review queue show in a frame. */
    @GetMapping(path = "{id}/preview", produces = MediaType.TEXT_HTML_VALUE)
    public String preview(@PathVariable long id) {
        return editionService.preview(id);
    }

    @PostMapping("{id}/submit")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void submit(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        editionService.submit(adminId(principal), id);
    }

    @PostMapping("{id}/withdraw")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void withdraw(@PathVariable long id) {
        editionService.withdraw(id);
    }

    @PostMapping("{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        editionService.approve(adminId(principal), id);
    }

    /** The note is what the editor who submitted the edition is asked to change. */
    @PostMapping(path = "{id}/request-changes", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void requestChanges(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id,
                               @RequestBody ReviewNoteRequest body) {
        Set<ConstraintViolation<ReviewNoteRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the review note failed.", violations);
        }
        editionService.requestChanges(adminId(principal), id, body.note());
    }

    @PostMapping("{id}/reopen")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reopen(@PathVariable long id) {
        editionService.reopen(id);
    }

    @PostMapping("{id}/mark-sent")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void markSent(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        editionService.markSent(adminId(principal), id);
    }
}
