package ai.generalcontracts.contracts;

import ai.generalcontracts.contracts.dto.Orders;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.service.annotation.GetExchange;
import org.springframework.web.service.annotation.HttpExchange;
import org.springframework.web.service.annotation.PostExchange;

/**
 * Contract for the orders API.
 * Base path: /api/orders (exposed under /gateway/api/orders by the facade).
 */
@Tag(name = "Orders", description = "Order management endpoints")
@HttpExchange("/api/orders")
public interface OrderApi {

    /** Create and save a new order — POST. */
    @Operation(summary = "Create a new order", description = "Creates and saves a new order")
    @PostExchange
    Orders create(@RequestBody Orders order);

    /** Retrieve all orders — GET. */
    @Operation(summary = "Get all orders", description = "Retrieves all orders")
    @GetExchange
    List<Orders> getAll();
}
