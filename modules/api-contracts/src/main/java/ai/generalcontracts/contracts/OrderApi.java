package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.Orders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Contract for the orders API.
 * Base path: /api/orders — the gateway facade mounted on this path is the
 * only public entry point.
 */
@Tag(name = "Orders", description = "Order management endpoints")
@SecurityRequirement(name = "bearerAuth")
@HttpExchange("/api/orders")
public interface OrderApi {

    /** Create and save a new order — POST. */
    @Operation(summary = "Create a new order", description = "Creates and saves a new order")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "Order created"),
        @ApiResponse(responseCode = "400", description = "Invalid order payload",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "401", description = "Authentication required",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "Caller lacks SCOPE_ORDER_WRITE",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @PostExchange
    Orders create(@RequestBody Orders order);

    /** Retrieve all orders — GET. */
    @Operation(summary = "Get all orders", description = "Retrieves all orders")
    @ApiResponses({
        @ApiResponse(responseCode = "200", description = "All orders"),
        @ApiResponse(responseCode = "401", description = "Authentication required",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class))),
        @ApiResponse(responseCode = "403", description = "Caller lacks SCOPE_ORDER_READ",
            content = @Content(mediaType = "application/problem+json",
                schema = @Schema(implementation = ProblemDetail.class)))
    })
    @GetExchange
    List<Orders> getAll();
}
