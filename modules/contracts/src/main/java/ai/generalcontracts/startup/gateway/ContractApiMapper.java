package ai.generalcontracts.startup.gateway;

/**
 * Translates between the api-contracts wire DTOs and the application's
 * model/adapter types. Kept explicit — a shape change on either side fails
 * compilation here rather than silently drifting.
 */
final class ContractApiMapper {

    private ContractApiMapper() {
    }

    static ai.generalcontracts.contracts.dto.Orders toContract(ai.generalcontracts.startup.model.Orders order) {
        return new ai.generalcontracts.contracts.dto.Orders(
            order.getId(), order.getCustomer(), order.getAmount(), order.getStatus());
    }

    static ai.generalcontracts.startup.model.Orders toModel(ai.generalcontracts.contracts.dto.Orders order) {
        ai.generalcontracts.startup.model.Orders model = new ai.generalcontracts.startup.model.Orders();
        model.setId(order.id());
        model.setCustomer(order.customer());
        model.setAmount(order.amount());
        model.setStatus(order.status());
        return model;
    }

    static ai.generalcontracts.startup.model.TransferRequest toModel(
            ai.generalcontracts.contracts.dto.TransferRequest request) {
        return new ai.generalcontracts.startup.model.TransferRequest(
            request.sourceWallet(),
            request.destinationWallet(),
            request.tokenIdentifier(),
            request.amount(),
            request.networkId(),
            request.idempotencyKey());
    }

    static ai.generalcontracts.contracts.dto.TransferResponse toContract(
            ai.generalcontracts.startup.model.TransferResponse response) {
        return new ai.generalcontracts.contracts.dto.TransferResponse(
            response.instructionId(),
            response.sourceWallet(),
            response.destinationWallet(),
            response.tokenIdentifier(),
            response.amount(),
            response.networkId(),
            ai.generalcontracts.contracts.dto.TransferStatus.valueOf(response.status().name()),
            response.reasonCode(),
            response.transactionHash(),
            response.createdAt(),
            response.updatedAt());
    }

    static ai.generalcontracts.contracts.dto.ChainStatus toContract(ai.generalcontracts.chain.ChainStatus status) {
        return new ai.generalcontracts.contracts.dto.ChainStatus(status.chainId(), status.latestBlock());
    }
}
