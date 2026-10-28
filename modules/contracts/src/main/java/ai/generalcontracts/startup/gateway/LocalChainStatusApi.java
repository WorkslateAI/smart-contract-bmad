package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.dto.ChainStatus;
import ai.generalcontracts.startup.controller.ChainStatusController;
import org.springframework.stereotype.Component;

/**
 * Backs the gateway ChainStatusApi with an in-process call to
 * ChainStatusController.
 */
@Component
public class LocalChainStatusApi implements ChainStatusApi {

    private final ChainStatusController chainStatusController;

    public LocalChainStatusApi(ChainStatusController chainStatusController) {
        this.chainStatusController = chainStatusController;
    }

    @Override
    public ChainStatus status() {
        return ContractApiMapper.toContract(chainStatusController.status());
    }
}
