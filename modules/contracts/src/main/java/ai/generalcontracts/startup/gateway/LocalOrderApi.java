package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.dto.Orders;
import ai.generalcontracts.startup.service.OrderService;
import java.util.List;
import org.springframework.stereotype.Component;

/**
 * Backs the gateway OrderApi with an in-process call to OrderService — the
 * facade delegates through the contract, no HTTP hop involved.
 */
@Component
public class LocalOrderApi implements OrderApi {

    private final OrderService orderService;

    public LocalOrderApi(OrderService orderService) {
        this.orderService = orderService;
    }

    @Override
    public Orders create(Orders order) {
        return ContractApiMapper.toContract(orderService.save(ContractApiMapper.toModel(order)));
    }

    @Override
    public List<Orders> getAll() {
        return orderService.getAll().stream().map(ContractApiMapper::toContract).toList();
    }
}
