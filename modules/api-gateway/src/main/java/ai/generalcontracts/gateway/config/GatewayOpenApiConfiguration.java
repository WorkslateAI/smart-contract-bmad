package ai.generalcontracts.gateway.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import java.util.List;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI document for the gateway surface. Path scoping to /gateway/** lives
 * in this module's application.yml; the contract interfaces carry the
 * operation/tag/schema annotations.
 */
@Configuration
public class GatewayOpenApiConfiguration {

    @Bean
    OpenAPI gatewayOpenAPI() {
        return new OpenAPI()
            .info(new Info()
                .title("Smart Contracts Gateway API")
                .version("1.0.0")
                .description("Gateway facade surface for orders, transfers, and chain status"))
            .servers(List.of(new Server().url("/").description("Default server")));
    }
}
