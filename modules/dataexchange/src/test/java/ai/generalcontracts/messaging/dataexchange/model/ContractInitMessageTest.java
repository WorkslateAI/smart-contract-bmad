package ai.generalcontracts.messaging.dataexchange.model;

import ai.generalcontracts.messaging.dataexchange.error.InvalidContractMessageException;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ContractInitMessageTest {

    private static ContractInitMessage valid() {
        return new ContractInitMessage(
                UUID.randomUUID().toString(), "contract-1", "corr-1", "{}", 1);
    }

    @Test
    void acceptsValidMessage() {
        assertThat(valid().schemaVersion()).isEqualTo(1);
    }

    @Test
    void rejectsBlankMessageId() {
        assertThatThrownBy(() -> new ContractInitMessage(" ", "c", "k", "{}", 1))
                .isInstanceOf(InvalidContractMessageException.class)
                .hasMessageContaining("messageId");
    }

    @Test
    void rejectsNonUuidMessageId() {
        assertThatThrownBy(() -> new ContractInitMessage("not-a-uuid", "c", "k", "{}", 1))
                .isInstanceOf(InvalidContractMessageException.class)
                .hasMessageContaining("UUID");
    }

    @Test
    void rejectsBlankContractId() {
        assertThatThrownBy(() -> new ContractInitMessage(
                UUID.randomUUID().toString(), "", "k", "{}", 1))
                .isInstanceOf(InvalidContractMessageException.class)
                .hasMessageContaining("contractId");
    }

    @Test
    void rejectsBlankCorrelationId() {
        assertThatThrownBy(() -> new ContractInitMessage(
                UUID.randomUUID().toString(), "c", " ", "{}", 1))
                .isInstanceOf(InvalidContractMessageException.class)
                .hasMessageContaining("correlationId");
    }

    @Test
    void rejectsUnsupportedSchemaVersion() {
        assertThatThrownBy(() -> new ContractInitMessage(
                UUID.randomUUID().toString(), "c", "k", "{}", 99))
                .isInstanceOf(InvalidContractMessageException.class)
                .hasMessageContaining("schemaVersion");
    }

    @Test
    void rejectsZeroSchemaVersion() {
        assertThatThrownBy(() -> new ContractInitMessage(
                UUID.randomUUID().toString(), "c", "k", "{}", 0))
                .isInstanceOf(InvalidContractMessageException.class);
    }
}
