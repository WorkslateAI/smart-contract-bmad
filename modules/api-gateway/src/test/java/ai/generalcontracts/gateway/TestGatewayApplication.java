package ai.generalcontracts.gateway;

import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * Test-only application class for the gateway module. Production wiring is in
 * GeneralContractApplication (modules/contracts), which scans this package —
 * this class only exists so module tests can boot the gateway context without
 * a second production entry point.
 */
@SpringBootApplication
public class TestGatewayApplication {
}
