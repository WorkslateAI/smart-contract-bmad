package ai.generalcontracts.gateway.error;

import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Renders failures on the gateway surface as RFC 9457 ProblemDetail.
 * Internal controllers throw ResponseStatusException and other ErrorResponse
 * types; status, title, and detail pass through unchanged. Scoped to the
 * facade package so the application's own /api/* error format is untouched.
 */
@RestControllerAdvice("ai.generalcontracts.gateway.controller")
public class GatewayExceptionHandler {

    @ExceptionHandler(ErrorResponseException.class)
    ResponseEntity<ProblemDetail> errorResponse(ErrorResponseException exception) {
        return ResponseEntity.status(exception.getStatusCode())
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(exception.getBody());
    }
}
