package ro.prospero.aidir.exception;

import java.util.List;

/**
 * Submitting a deal whose dates are no longer free. The violations read like the submission rules', so the
 * form shows them under the placement's tab, but the request was well-formed: it lost to someone else's
 * booking, which is a conflict rather than a bad request.
 */
public class SlotUnavailableException extends ApiPayloadValidationException {
    public SlotUnavailableException(List<String> constraintViolations) {
        super("Some of these dates are no longer available.", constraintViolations);
    }
}
