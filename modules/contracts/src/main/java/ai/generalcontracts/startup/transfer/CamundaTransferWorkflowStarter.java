package ai.generalcontracts.startup.transfer;

import ai.generalcontracts.startup.transfer.TransferInstruction;
import io.camunda.client.CamundaClient;
import java.util.Map;

public final class CamundaTransferWorkflowStarter implements TransferWorkflowStarter {
    private final CamundaClient client;

    public CamundaTransferWorkflowStarter(CamundaClient client) {
        this.client = client;
    }

    @Override
    public void start(TransferInstruction instruction) {
        client.newPublishMessageCommand()
            .messageName("TransferInstructionReceived")
            .correlationKey(instruction.getInstructionId())
            .messageId("transfer-instruction:" + instruction.getInstructionId())
            .variables(Map.of(
                "instructionId", instruction.getInstructionId(),
                "amlCorrelationKey", instruction.getInstructionId() + ":AML",
                "sanctionsCorrelationKey", instruction.getInstructionId() + ":SANCTIONS"
            ))
            .send()
            .join();
    }
}
