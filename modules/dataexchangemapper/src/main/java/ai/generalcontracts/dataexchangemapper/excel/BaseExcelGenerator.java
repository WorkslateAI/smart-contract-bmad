package ai.generalcontracts.dataexchangemapper.excel;

import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

import org.apache.velocity.VelocityContext;
import org.apache.velocity.app.VelocityEngine;

import jxl.WorkbookSettings;

/**
 * Base class for Velocity-driven SpreadsheetML (Excel XML) generators.
 *
 * <p>Concrete subclasses are Spring {@code @Component} beans that supply a
 * classpath {@code .vm} template and a model built from the input data. The
 * merged output is returned as UTF-8 bytes.
 *
 * @param <T> the input data type rendered into the template
 */
public abstract class BaseExcelGenerator<T> {
	public static final boolean debug = true;

	public static final String HEADER = "<?xml version=\"1.0\"?>\n";

	public static final String JAXB_BASE_DATAMODEL = "build.generated.datamodel";

	protected final VelocityEngine velocityEngine;

	/**
	 * Creates a new instance of the generator with the specified Velocity engine.
	 *
	 * @param velocityEngine the Velocity engine to use
	 */
	protected BaseExcelGenerator(VelocityEngine velocityEngine) {
		this.velocityEngine = Objects.requireNonNull(velocityEngine, "velocityEngine must not be null");
	}

	/**
	 * Classpath location of the {@code .vm} template relative to the resources
	 * root, e.g. {@code "templates/contract-report.vm"}.
	 *
	 * @return the classpath-relative template path
	 */
	protected abstract String getTemplatePath();

	/**
	 * Build the model entries exposed to the {@link VelocityContext} for the
	 * given data.
	 *
	 * @param data the input data
	 * @return model entries keyed by template variable name
	 */
	protected abstract Map<String, Object> buildModel(T data);

	/**
	 * Merge the template with the model built from {@code data} and return the
	 * rendered document as UTF-8 bytes.
	 *
	 * @param data the input data
	 * @return the rendered SpreadsheetML document
	 */
	public byte[] generate(T data) {
		VelocityContext context = new VelocityContext(new HashMap<>(buildModel(data)));
		StringWriter writer = new StringWriter();
		velocityEngine.mergeTemplate(getTemplatePath(), StandardCharsets.UTF_8.name(), context, writer);
		return writer.toString().getBytes(StandardCharsets.UTF_8);
	}

}
