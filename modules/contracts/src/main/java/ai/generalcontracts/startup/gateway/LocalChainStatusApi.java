package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.chain.ChainRpcClient;
import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.dto.ChainStatus;
import org.springframework.stereotype.Component;

/**
 * Backs the gateway ChainStatusApi with an in-process call to ChainRpcClient
 * — the facade delegates through the contract, no HTTP hop involved.
 */
@Component
public class LocalChainStatusApi implements ChainStatusApi {

    private final ChainRpcClient chainRpcClient;

    public LocalChainStatusApi(ChainRpcClient chainRpcClient) {
        this.chainRpcClient = chainRpcClient;
    }

    @Override
    public ChainStatus status() {
        return ContractApiMapper.toContract(chainRpcClient.status());
    }
}
