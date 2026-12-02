Act as a Senior Java and Spring Boot Architect. Integrate Apache Velocity (`VelocityEngine`) into a multi-module Spring Boot 4.x application using Gradle and Java 25+, placing all changes strictly within the `modules/dataexchangemapper` submodule.

Requirements:
1. Gradle Configuration (`modules/dataexchangemapper/build.gradle` or `build.gradle.kts`):
   - Add the latest compatible `org.apache.velocity:velocity-engine-core` dependency (version `2.4.1+`, do not use deprecated `spring-boot-starter-velocity`).
   - Ensure compatibility with Spring Boot 4.x and Jakarta EE namespaces.

2. VelocityEngine Bean Configuration (`modules/dataexchangemapper/src/main/java/...`):
   - Create a `@Configuration` class (`VelocityConfig`) inside the `dataexchangemapper` package structure that exposes a `VelocityEngine` `@Bean`.
   - Configure `ClasspathResourceLoader` to load `.vm` templates from `modules/dataexchangemapper/src/main/resources/templates/` using UTF-8 encoding.
   - Ensure the configuration is picked up by the parent application via `@ComponentScan` or Spring Boot auto-configuration (`META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports`) if `modules/dataexchangemapper` uses a distinct base package.

3. BaseExcelGenerator Architecture (`modules/dataexchangemapper/src/main/java/...`):
   - Create a generic abstract class `BaseExcelGenerator<T>` designed to be extended by concrete Spring `@Component` beans.
   - Use constructor injection (`protected BaseExcelGenerator(VelocityEngine velocityEngine)`) rather than field injection so subclasses cleanly inherit and register as Spring beans.
   - Define abstract methods `getTemplatePath()` and `buildModel(T data)` alongside a `generate(T data)` method that merges the `VelocityContext` and returns `byte[]`.

4. Example Implementation & Template (`modules/dataexchangemapper`):
   - Provide one concrete `@Component` subclass extending `BaseExcelGenerator<T>` using constructor injection.
   - Provide a sample SpreadsheetML (`.vm`) template located in `modules/dataexchangemapper/src/main/resources/templates/`.
   - Provide a unit test in `modules/dataexchangemapper/src/test/java/...` verifying that `VelocityEngine` resolves the template from the module classpath and generates valid output.
