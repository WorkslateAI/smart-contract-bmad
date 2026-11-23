package ai.generalcontracts.startup.gateway;

import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.contracts.dto.TransferRequest;
import ai.generalcontracts.contracts.dto.TransferResponse;
import ai.generalcontracts.startup.security.AssetEntitlementGuard;
import ai.generalcontracts.startup.security.AssetPermission;
import ai.generalcontracts.startup.transfer.TransferCreateCommand;
import ai.generalcontracts.startup.transfer.TransferInstruction;
import ai.generalcontracts.startup.transfer.TransferLifecycleService;
import ai.generalcontracts.startup.transfer.TransferWorkflowStarter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ResponseStatusException;

/**
 * Backs the gateway TransferApi with in-process calls to the transfer
 * services — the behavior the removed TransferController carried now lives
 * here: tenant/principal resolution from the SecurityContext, entitlement
 * enforcement, lifecycle create + workflow start, and caller-scoped reads.
 * The bearer token travels in the SecurityContext, so the contract's
 * authorization parameter is unused here. Mirrors the removed controller's
 * own enablement flag.
 */
@Component
@ConditionalOnProperty(name = "app.transfer.api.enabled", havingValue = "true")
public class LocalTransferApi implements TransferApi {

    private final TransferLifecycleService lifecycle;
    private final AssetEntitlementGuard entitlementGuard;
    private final TransferWorkflowStarter workflowStarter;

    public LocalTransferApi(
        TransferLifecycleService lifecycle,
        AssetEntitlementGuard entitlementGuard,
        TransferWorkflowStarter workflowStarter
    ) {
        this.lifecycle = lifecycle;
        this.entitlementGuard = entitlementGuard;
        this.workflowStarter = workflowStarter;
    }

    @Override
    public ResponseEntity<TransferResponse> create(TransferRequest request, String authorization) {
        JwtAuthenticationToken authentication = authentication();
        String principal = authentication.getToken().getSubject();
        String tenant = authentication.getToken().getClaimAsString("tenant_id");
        if (!StringUtils.hasText(principal) || !StringUtils.hasText(tenant)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "A verified tenant principal is required");
        }
        entitlementGuard.requirePermission(tenant, request.sourceWallet(), AssetPermission.ASSET_WRITE);
        TransferInstruction created = lifecycle.create(new TransferCreateCommand(
            request.sourceWallet(),
            request.destinationWallet(),
            request.tokenIdentifier(),
            request.amount(),
            request.networkId(),
            request.idempotencyKey(),
            tenant,
            principal
        ));
        TransferInstruction started = lifecycle.startWorkflow(created.getInstructionId(), workflowStarter);
        return ResponseEntity.accepted().body(ContractApiMapper.toContract(started));
    }

    @Override
    public TransferResponse get(String instructionId, String authorization) {
        JwtAuthenticationToken authentication = authentication();
        TransferInstruction instruction = lifecycle.get(instructionId);
        String principal = authentication.getToken().getSubject();
        String tenant = authentication.getToken().getClaimAsString("tenant_id");
        if (!instruction.getInitiatingPrincipal().equals(principal)
            || !instruction.getTenantId().equals(tenant)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Transfer instruction not found");
        }
        entitlementGuard.requirePermission(tenant, instruction.getSourceWallet(), AssetPermission.ASSET_READ);
        return ContractApiMapper.toContract(instruction);
    }

    private static JwtAuthenticationToken authentication() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication instanceof JwtAuthenticationToken jwt) {
            return jwt;
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "A verified tenant principal is required");
    }
}
