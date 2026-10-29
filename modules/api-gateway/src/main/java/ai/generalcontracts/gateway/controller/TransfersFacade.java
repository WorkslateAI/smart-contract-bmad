package ai.generalcontracts.gateway.controller;

import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Facade for /api/transfers — the contract-published entry point; the legacy
 * TransferController is removed. Implements TransferApi so its signatures
 * cannot drift from the contract. The caller's JwtAuthenticationToken is
 * established by the resource-server chain and read from the SecurityContext
 * by the in-process delegate, so tenant/principal checks apply unchanged;
 * when app.transfer.api.enabled=false this facade is absent and requests
 * fall through to the deny-all rules.
 */
@RestController
@ConditionalOnProperty(name = "app.transfer.api.enabled", havingValue = "true")
public class TransfersFacade implements TransferApi {

    private final TransferApi transferApi;

    public TransfersFacade(TransferApi transferApi) {
        this.transferApi = transferApi;
    }

    @Override
    @PostMapping
    public ResponseEntity<TransferResponse> create(
        @Valid @RequestBody TransferRequest request,
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    ) {
        return transferApi.create(request, authorization);
    }

    @Override
    @GetMapping("/{instructionId}")
    public TransferResponse get(
        @PathVariable String instructionId,
        @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization
    ) {
        return transferApi.get(instructionId, authorization);
    }
}
