package ai.generalcontracts.startup.controller;

import ai.generalcontracts.startup.model.Orders;
import ai.generalcontracts.startup.service.OrderService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/orders")
@RequiredArgsConstructor
@Tag(name = "Orders", description = "Order management endpoints")
public class OrderController {

    private final OrderService service;

    @PostMapping
    @Operation(summary = "Create a new order", description = "Creates and saves a new order")
    public Orders create(@Valid @RequestBody Orders order) {
        return service.save(order);
    }

    @GetMapping
    @Operation(summary = "Get all orders", description = "Retrieves all orders")
    public List<Orders> getAll() {
        return service.getAll();
    }
}
