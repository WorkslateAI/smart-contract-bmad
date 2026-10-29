package ai.generalcontracts.gateway.controller;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.dto.ChainStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facade for /api/chain — the contract-published entry point; the legacy
 * ChainStatusController is removed. Implements ChainStatusApi so its
 * signatures cannot drift from the contract.
 */
@RestController
public class ChainStatusFacade implements ChainStatusApi {

    private final ChainStatusApi chainStatusApi;

    public ChainStatusFacade(ChainStatusApi chainStatusApi) {
        this.chainStatusApi = chainStatusApi;
    }

    @Override
    @GetMapping("/status")
    public ChainStatus status() {
        return chainStatusApi.status();
    }
}
