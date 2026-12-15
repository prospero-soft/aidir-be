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
import ro.prospero.aidir.data.ToolPromotionDTO;
import ro.prospero.aidir.data.ToolPromotionPayload;
import ro.prospero.aidir.data.ToolPromotionSummaryDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.security.AccountPrincipal;
import ro.prospero.aidir.service.ToolPromotionService;

import java.util.List;
import java.util.Set;
import java.util.UUID;

import static ro.prospero.aidir.endpoint.VendorPrincipals.vendorId;

/**
 * The signed-in vendor's tool promotions. The account is always the session's, so the ids in these routes
 * only ever reach that vendor's own promotions. Saving takes the form as JSON: a promotion has no files.
 */
@RestController
@RequestMapping(path = "api/vendor/tool-promotions", produces = MediaType.APPLICATION_JSON_VALUE)
public class VendorToolPromotionEndpoint {
    private final ToolPromotionService toolPromotionService;
    private final Validator validator;

    public VendorToolPromotionEndpoint(ToolPromotionService toolPromotionService, Validator validator) {
        this.toolPromotionService = toolPromotionService;
        this.validator = validator;
    }

    @GetMapping
    public List<ToolPromotionSummaryDTO> list(@AuthenticationPrincipal AccountPrincipal principal) {
        return toolPromotionService.list(vendorId(principal));
    }

    @GetMapping("{id}")
    public ToolPromotionDTO get(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        return toolPromotionService.get(vendorId(principal), id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ToolPromotionDTO create(@AuthenticationPrincipal AccountPrincipal principal,
                                   @RequestBody ToolPromotionPayload body) {
        long accountId = vendorId(principal);
        validate(body);
        return toolPromotionService.create(accountId, body);
    }

    @PutMapping(path = "{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ToolPromotionDTO update(@AuthenticationPrincipal AccountPrincipal principal,
                                   @PathVariable long id,
                                   @RequestBody ToolPromotionPayload body) {
        long accountId = vendorId(principal);
        validate(body);
        return toolPromotionService.update(accountId, id, body);
    }

    /** {@code holdId} is the submitting form's hold on promo slots, for what it held to be let go. */
    @PostMapping("{id}/submit")
    public ToolPromotionDTO submit(@AuthenticationPrincipal AccountPrincipal principal,
                                   @PathVariable long id,
                                   @RequestParam(required = false) UUID holdId) {
        return toolPromotionService.submit(vendorId(principal), id, holdId);
    }

    @PostMapping("{id}/withdraw")
    public ToolPromotionDTO withdraw(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        return toolPromotionService.withdraw(vendorId(principal), id);
    }

    @PostMapping("{id}/cancel")
    public ToolPromotionDTO cancel(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        return toolPromotionService.cancel(vendorId(principal), id);
    }

    @DeleteMapping("{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable long id) {
        toolPromotionService.delete(vendorId(principal), id);
    }

    private void validate(ToolPromotionPayload body) {
        Set<ConstraintViolation<ToolPromotionPayload>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the promotion failed.", violations);
        }
    }
}
