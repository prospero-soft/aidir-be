package ro.prospero.aidir.endpoint;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import ro.prospero.aidir.data.SlotAvailabilityDTO;
import ro.prospero.aidir.data.SlotHoldDTO;
import ro.prospero.aidir.data.SlotHoldRequest;
import ro.prospero.aidir.data.ToolPlacement;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.security.AccountPrincipal;
import ro.prospero.aidir.service.ToolSlotHoldService;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static ro.prospero.aidir.endpoint.VendorPrincipals.vendorId;

/**
 * The promo slots behind the tool promotion form's schedule, as {@link VendorDealSlotEndpoint} is for the
 * deal form's. Only tool placements are known here, so a form can never hold a deal slot through it.
 */
@RestController
@RequestMapping(path = "api/vendor/tool-promo-slots", produces = MediaType.APPLICATION_JSON_VALUE)
public class VendorToolPromoSlotEndpoint {
    private final ToolSlotHoldService toolSlotHolds;
    private final Validator validator;

    public VendorToolPromoSlotEndpoint(ToolSlotHoldService toolSlotHolds, Validator validator) {
        this.toolSlotHolds = toolSlotHolds;
        this.validator = validator;
    }

    @GetMapping("availability")
    public SlotAvailabilityDTO<ToolPlacement> availability(@AuthenticationPrincipal AccountPrincipal principal,
                                                           @RequestParam String placement,
                                                           @RequestParam(required = false) String category,
                                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                                           LocalDate from,
                                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
                                                           LocalDate to) {
        long accountId = vendorId(principal);
        ToolPlacement known = ToolPlacement.find(placement).orElseThrow(() -> new ApiPayloadValidationException(
                "Reading the availability failed.", List.of("placement: not a tool placement")));
        return toolSlotHolds.availability(accountId, known, category, from, to);
    }

    @PutMapping(path = "holds/{holdId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SlotHoldDTO<ToolPlacement> hold(@AuthenticationPrincipal AccountPrincipal principal,
                                           @PathVariable UUID holdId,
                                           @RequestBody SlotHoldRequest<ToolPlacement> body) {
        long accountId = vendorId(principal);
        Set<ConstraintViolation<SlotHoldRequest<ToolPlacement>>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the hold failed.", violations);
        }
        return toolSlotHolds.holdOnly(accountId, holdId, body);
    }

    /** What the form sends as it closes. Releasing twice, or a hold already lapsed, is the same as once. */
    @DeleteMapping("holds/{holdId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void release(@AuthenticationPrincipal AccountPrincipal principal, @PathVariable UUID holdId) {
        toolSlotHolds.deleteHold(vendorId(principal), holdId);
    }
}
