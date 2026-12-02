package ai.generalcontracts.dataexchangemapper.excel;

import java.util.Objects;

/**
 * One row of a contract export rendered into a SpreadsheetML worksheet.
 */
public record ContractExportRow(String contractId, String counterparty, String status) {

	public ContractExportRow {
		Objects.requireNonNull(contractId, "contractId must not be null");
		Objects.requireNonNull(counterparty, "counterparty must not be null");
		Objects.requireNonNull(status, "status must not be null");
	}
}
