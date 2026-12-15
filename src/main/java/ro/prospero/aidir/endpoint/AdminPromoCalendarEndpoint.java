package ro.prospero.aidir.endpoint;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import ro.prospero.aidir.data.PromoCalendarDTO;
import ro.prospero.aidir.data.PromoDayPositionsRequest;
import ro.prospero.aidir.data.PromoSlotDTO;
import ro.prospero.aidir.exception.ApiPayloadValidationException;
import ro.prospero.aidir.service.PromoCalendarService;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * The promo slots' calendars: what each day has room for, and closing or resizing a day. Admin only, which
 * SecurityConfig enforces for everything under {@code /api/admin}. A slot split by category takes the
 * category as {@code scope}; the others take none.
 */
@RestController
@RequestMapping(path = "api/admin/promo-calendar", produces = MediaType.APPLICATION_JSON_VALUE)
public class AdminPromoCalendarEndpoint {
    private final PromoCalendarService calendarService;
    private final Validator validator;

    public AdminPromoCalendarEndpoint(PromoCalendarService calendarService, Validator validator) {
        this.calendarService = calendarService;
        this.validator = validator;
    }

    @GetMapping
    public List<PromoSlotDTO> slots() {
        return calendarService.slots();
    }

    @GetMapping("{slot}")
    public PromoCalendarDTO days(@PathVariable String slot,
                                 @RequestParam(required = false) String scope,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        return calendarService.days(slot, scope, from, to);
    }

    @PutMapping(path = "{slot}/days/{day}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PromoCalendarDTO.Day setPositions(@PathVariable String slot,
                                             @PathVariable @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day,
                                             @RequestParam(required = false) String scope,
                                             @RequestBody PromoDayPositionsRequest body) {
        Set<ConstraintViolation<PromoDayPositionsRequest>> violations = validator.validate(body);
        if (!violations.isEmpty()) {
            throw new ApiPayloadValidationException("Validating the day failed.", violations);
        }
        return calendarService.setPositions(slot, scope, day, body.positions());
    }
}
