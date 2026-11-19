package ai.generalcontracts.messaging.dataexchange.service;

import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;

/**
 * Business extension point invoked inside the processing transaction, after the inbox
 * claim and before the inbox is marked completed.
 *
 * <p>Implementations must perform their writes on the same transaction context (the
 * default implementation persists the {@code contract_initializations} document). Any
 * exception propagates, rolls back the transaction, and triggers retry — giving
 * at-least-once processing.
 */
public interface ContractInitializationHandler {

    void onContractInit(ContractInitMessage message, KafkaMessageMetadata metadata);
}
