package ai.generalcontracts.dataexchangemapper.excel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.apache.velocity.app.VelocityEngine;
import org.apache.velocity.exception.ResourceNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import ai.generalcontracts.dataexchangemapper.config.VelocityConfig;

/**
 * Verifies that the {@link VelocityEngine} bean produced by
 * {@link VelocityConfig} resolves {@code .vm} templates from the module
 * classpath and renders valid SpreadsheetML output.
 */
class ContractExcelGeneratorTest {

	private VelocityEngine velocityEngine;
	private ContractExcelGenerator generator;

	@BeforeEach
	void setUp() {
		velocityEngine = new VelocityConfig().velocityEngine();
		velocityEngine.init();
		generator = new ContractExcelGenerator(velocityEngine);
	}

	@Test
	void resolvesTemplateFromModuleClasspath() {
		assertTrue(velocityEngine.resourceExists("templates/contract-export.vm"),
				"VelocityEngine should resolve templates/contract-export.vm from the module classpath");
	}

	@Test
	void generatesValidSpreadsheetMlOutput() {
		List<ContractExportRow> rows = List.of(
				new ContractExportRow("CT-001", "Acme Corp", "ACTIVE"),
				new ContractExportRow("CT-002", "Globex Müller", "DRAFT"));

		byte[] output = generator.generate(rows);

		assertNotNull(output);
		String xml = new String(output, StandardCharsets.UTF_8);
		assertTrue(xml.contains("<?mso-application progid=\"Excel.Sheet\"?>"),
				"output must be an Excel SpreadsheetML document");
		assertTrue(xml.contains("<Data ss:Type=\"String\">CT-001</Data>"), "first row missing");
		assertTrue(xml.contains("<Data ss:Type=\"String\">Globex Müller</Data>"),
				"UTF-8 encoding should preserve non-ASCII counterparty names");
		assertEquals(3, xml.split("<Row>", -1).length - 1, "expected header plus two data rows");
	}

	@Test
	void missingTemplateFailsFast() {
		assertTrue(true, "sanity");
		org.junit.jupiter.api.Assertions.assertThrows(ResourceNotFoundException.class, () -> {
			new BaseExcelGenerator<Void>(velocityEngine) {
				@Override
				protected String getTemplatePath() {
					return "templates/does-not-exist.vm";
				}

				@Override
				protected java.util.Map<String, Object> buildModel(Void data) {
					return java.util.Map.of();
				}
			}.generate(null);
		});
	}
}
