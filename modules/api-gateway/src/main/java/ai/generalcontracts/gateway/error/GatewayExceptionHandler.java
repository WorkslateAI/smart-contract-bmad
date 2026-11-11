package ai.generalcontracts.gateway.error;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Renders failures on the gateway surface as RFC 9457 ProblemDetail.
 * In-process delegates throw ResponseStatusException and other ErrorResponse
 * types; status, title, and detail pass through unchanged (4xx preserved,
 * downstream 5xx surfaced as 502/503/504 by the delegate). Scoped to the
 * facade package, the only public surface.
 */
@RestControllerAdvice("ai.generalcontracts.gateway.controller")
public class GatewayExceptionHandler {

    @ExceptionHandler(ErrorResponseException.class)
    ResponseEntity<ProblemDetail> errorResponse(ErrorResponseException exception) {
        // getHeaders() carries any challenge headers the delegate set (e.g.
        // WWW-Authenticate on client-authentication failures); usually empty.
        return ResponseEntity.status(exception.getStatusCode())
            .headers(exception.getHeaders())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(exception.getBody());
    }

    /**
     * Mirrors the removed TransferApiExceptionHandler: business-layer
     * IllegalArgumentException (e.g. an amount outside the supported decimal
     * range) becomes a 400 invalid_transfer problem.
     */
    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<ProblemDetail> invalidTransfer(IllegalArgumentException exception) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST, "Transfer request is invalid");
        problem.setTitle("Invalid transfer request");
        problem.setProperty("error", "invalid_transfer");
        return ResponseEntity.badRequest()
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(problem);
    }
}
