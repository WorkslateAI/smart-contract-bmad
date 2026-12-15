package ai.generalcontracts.startup.transfer;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface TransferInstructionRepository extends MongoRepository<TransferInstruction, String> {
    Optional<TransferInstruction> findByTenantIdAndInitiatingPrincipalAndIdempotencyKey(
        String tenantId,
        String initiatingPrincipal,
        String idempotencyKey
    );

    List<TransferInstruction> findByStatusInAndUpdatedAtBefore(Collection<TransferStatus> statuses, Instant cutoff);
}
