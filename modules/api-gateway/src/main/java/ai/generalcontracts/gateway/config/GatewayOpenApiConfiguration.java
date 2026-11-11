package ai.generalcontracts.gateway.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI document for the gateway surface. Path scoping to /api/** is set
 * via springdoc.paths-to-match in application.yaml; the contract interfaces
 * carry the operation/tag/schema/response annotations. The bearerAuth scheme
 * declared here matches the @SecurityRequirement on each contract interface.
 */
@Configuration
public class GatewayOpenApiConfiguration {

    @Bean
    OpenAPI gatewayOpenAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("Smart Contracts Gateway API")
                .version("1.0.0")
                .description("Contract-first gateway surface for orders, transfers, and chain status"))
            .servers(List.of(new Server().url("/").description("Default server")))
            .components(new Components()
                .addSecuritySchemes("bearerAuth", new SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("bearer")
                    .bearerFormat("JWT"))
                .addSecuritySchemes("basicAuth", new SecurityScheme()
                    .type(SecurityScheme.Type.HTTP)
                    .scheme("basic")));
    }
}
