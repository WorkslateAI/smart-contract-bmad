package ai.generalcontracts.startup.transfer;

import java.util.List;
import org.springframework.data.mongodb.repository.MongoRepository;

public interface OperationalAlertRepository extends MongoRepository<OperationalAlert, String> {
    List<OperationalAlert> findByInstructionIdOrderByOccurredAtAsc(String instructionId);
}
