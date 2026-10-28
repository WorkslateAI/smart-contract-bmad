package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.dto.Orders;
import ai.generalcontracts.startup.controller.OrderController;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Backs the gateway OrderApi with an in-process call to OrderController —
 * the facade delegates through the contract, no HTTP hop involved.
 */
@Component
public class LocalOrderApi implements OrderApi {

    private final OrderController orderController;

    public LocalOrderApi(OrderController orderController) {
        this.orderController = orderController;
    }

    @Override
    public Orders create(Orders order) {
        return ContractApiMapper.toContract(orderController.create(ContractApiMapper.toModel(order)));
    }

    @Override
    public List<Orders> getAll() {
        return orderController.getAll().stream().map(ContractApiMapper::toContract).toList();
    }
}
