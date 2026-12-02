package ai.generalcontracts.dataexchangemapper.config;

import java.nio.charset.StandardCharsets;
import java.util.Properties;

import org.apache.velocity.app.Velocity;
import org.apache.velocity.app.VelocityEngine;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;

/**
 * Auto-configuration for the Apache Velocity engine used by the data-exchange
 * mapper module.
 *
 * <p>The engine resolves {@code .vm} templates from the module classpath
 * ({@code src/main/resources/templates/}) via {@link org.apache.velocity.runtime.resource.loader.ClasspathResourceLoader}
 * and renders them as UTF-8. Registered through
 * {@code META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports}
 * because {@code ai.generalcontracts.dataexchangemapper} is outside the parent
 * application's component-scan base packages.
 */
@AutoConfiguration
@ComponentScan(basePackages = "ai.generalcontracts.dataexchangemapper")
public class VelocityConfig {

	@Bean(initMethod = "init")
	@ConditionalOnMissingBean(VelocityEngine.class)
	public VelocityEngine velocityEngine() {
		Properties properties = new Properties();
		properties.setProperty(Velocity.RESOURCE_LOADER, "classpath");
		properties.setProperty("resource.loader.classpath.class",
				"org.apache.velocity.runtime.resource.loader.ClasspathResourceLoader");
		properties.setProperty(Velocity.INPUT_ENCODING, StandardCharsets.UTF_8.name());
		return new VelocityEngine(properties);
	}
}
