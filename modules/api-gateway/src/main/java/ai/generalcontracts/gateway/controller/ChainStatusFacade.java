package ai.generalcontracts.gateway.controller;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.dto.ChainStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facade for /gateway/api/chain (the /gateway prefix separates the gateway
 * surface from the real controllers in the single app). Implements
 * ChainStatusApi so its signatures cannot drift from the contract.
 */
@RestController
@RequestMapping("/gateway/api/chain")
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
