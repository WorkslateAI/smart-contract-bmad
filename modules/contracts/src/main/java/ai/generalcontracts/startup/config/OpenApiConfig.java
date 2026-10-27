package ai.generalcontracts.startup.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Value("${spring.application.name:smart-contracts-startup}")
    private String applicationName;

    @Value("${spring.application.version:1.0.0-SNAPSHOT}")
    private String applicationVersion;

    @Bean
    public OpenAPI customOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Smart Contracts API")
                        .version(applicationVersion)
                        .description("API for smart contract operations including transfers, orders, and chain status"))
                .servers(List.of(
                        new Server().url("/").description("Default server")
                ));
    }
}
