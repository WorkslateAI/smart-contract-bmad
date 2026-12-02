package ai.generalcontracts.dataexchangemapper.excel;

import java.util.List;
import java.util.Map;

import org.apache.velocity.app.VelocityEngine;
import org.springframework.stereotype.Component;

/**
 * Sample SpreadsheetML generator rendering contract export rows into an Excel
 * XML workbook via the shared {@link VelocityEngine} bean.
 */
@Component
public class ContractExcelGenerator extends BaseExcelGenerator<List<ContractExportRow>> {
	private static final String TEMPLATE_PATH = "templates/contract-export.vm";

	public ContractExcelGenerator(VelocityEngine velocityEngine) {
		super(velocityEngine);
	}

	@Override
	protected String getTemplatePath() {
		return TEMPLATE_PATH;
	}

	@Override
	protected Map<String, Object> buildModel(List<ContractExportRow> data) {
		return Map.of("rows", List.copyOf(data));
	}

}
