package ro.prospero.aidir.endpoint;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ro.prospero.aidir.data.RejectDealRequest;
import ro.prospero.aidir.data.ToolPromotionDTO;
import ro.prospero.aidir.data.ToolPromotionPayload;
import ro.prospero.aidir.data.ToolPromotionReviewDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.service.ToolPromotionReviewService;

import java.util.List;
import java.util.Set;

/**
 * Tool promotion moderation, and the development helpers that fill and clear the queue. Admin only, which
 * SecurityConfig enforces for everything under {@code /api/admin}.
 */
@RestController
@RequestMapping(path = "api/admin/tool-promotions", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminToolPromotionEndpoint {
    private final ToolPromotionReviewService reviewService;
    private final Validator validator;

    public AdminToolPromotionEndpoint(ToolPromotionReviewService reviewService, Validator validator) {
        this.reviewService = reviewService;
        this.validator = validator;
    }

    @GetMapping("queue")
    public List<ToolPromotionReviewDTO> queue() {
        return reviewService.queue();
    }

    @PostMapping("{id}/approve")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approve(@PathVariable long id) {
        reviewService.approve(id);
    }

    @PostMapping(path = "{id}/reject", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(@PathVariable long id, @RequestBody RejectDealRequest body) {
        Set<ConstraintViolation<RejectDealRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the rejection failed.", violations);
        }
        reviewService.reject(id, body.reason());
    }

    @PostMapping("devApproveAll")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveAllInQueue() {
        reviewService.devApproveAll();
    }

    /** Deletes the promotions the Dev Console's tool promo slot filler made, and answers how many there were. */
    @PostMapping("devClearPromos")
    public int clearDevPromos() {
        return reviewService.devClearPromos();
    }

    /** A synthetic promotion, created and submitted for the vendor at {@code vendorIndex}. */
    @PostMapping(path = "devSubmit", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ToolPromotionDTO devSubmit(@RequestParam int vendorIndex,
                                      @RequestParam(required = false) Integer startedDaysAgo,
                                      @RequestBody ToolPromotionPayload body) {
        Set<ConstraintViolation<ToolPromotionPayload>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the promotion failed.", violations);
        }
        return reviewService.devSubmit(vendorIndex, startedDaysAgo, body);
    }
}
