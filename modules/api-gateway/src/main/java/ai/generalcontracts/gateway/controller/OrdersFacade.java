package ai.generalcontracts.gateway.controller;

import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.dto.Orders;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facade for /gateway/api/orders (the /gateway prefix separates the gateway
 * surface from the real controllers in the single app). Implements OrderApi
 * so its signatures cannot drift from the contract; MVC annotations are
 * re-declared on the implementation because @*Exchange annotations are not
 * request mappings.
 */
@RestController
@RequestMapping("/gateway/api/orders")
public class OrdersFacade implements OrderApi {

    private final OrderApi orderApi;

    public OrdersFacade(OrderApi orderApi) {
        this.orderApi = orderApi;
    }

    @Override
    @PostMapping
    public Orders create(@Valid @RequestBody Orders order) {
        return orderApi.create(order);
    }

    @Override
    @GetMapping
    public List<Orders> getAll() {
        return orderApi.getAll();
    }
}
