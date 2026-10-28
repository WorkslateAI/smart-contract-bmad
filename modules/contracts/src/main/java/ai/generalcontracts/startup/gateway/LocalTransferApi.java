package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import ai.generalcontracts.startup.controller.TransferController;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

/**
 * Backs the gateway TransferApi with an in-process call to
 * TransferController. The bearer token travels in the SecurityContext, so the
 * contract's authorization parameter is unused here — the controller is
 * invoked with the same authentication the resource-server chain established
 * for the facade request. Mirrors the controller's own enablement flag.
 */
@Component
@ConditionalOnProperty(name = "app.transfer.api.enabled", havingValue = "true")
public class LocalTransferApi implements TransferApi {

    private final TransferController transferController;

    public LocalTransferApi(TransferController transferController) {
        this.transferController = transferController;
    }

    @Override
    public ResponseEntity<TransferResponse> create(TransferRequest request, String authorization) {
        ResponseEntity<ai.generalcontracts.startup.model.TransferResponse> created =
            transferController.create(ContractApiMapper.toModel(request), authentication());
        return ResponseEntity.status(created.getStatusCode())
            .body(ContractApiMapper.toContract(created.getBody()));
    }

    @Override
    public TransferResponse get(String instructionId, String authorization) {
        return ContractApiMapper.toContract(transferController.get(instructionId, authentication()));
    }

    private static JwtAuthenticationToken authentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A verified tenant principal is required");
    }
}
