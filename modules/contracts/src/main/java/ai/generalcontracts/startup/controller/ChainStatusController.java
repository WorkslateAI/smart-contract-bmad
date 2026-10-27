package ai.generalcontracts.startup.controller;

import ai.generalcontracts.chain.ChainRpcClient;
import ai.generalcontracts.chain.ChainStatus;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/chain")
@Tag(name = "Chain Status", description = "Blockchain status and information endpoints")
public class ChainStatusController {
    private final ChainRpcClient chainRpcClient;

    public ChainStatusController(ChainRpcClient chainRpcClient) {
        this.chainRpcClient = chainRpcClient;
    }

    @GetMapping("/status")
    @Operation(summary = "Get blockchain status", description = "Retrieves current blockchain status information")
    public ChainStatus status() {
        return chainRpcClient.status();
    }
}
