package ai.generalcontracts.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.gateway.controller.ChainStatusFacade;
import ai.generalcontracts.gateway.controller.OrdersFacade;
import ai.generalcontracts.gateway.controller.TransfersFacade;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Confirms every facade implements its contract interface, every contract
 * method carries a (merged) @HttpExchange method mapping, and the interface's
 * base path is the suffix of the facade's @RequestMapping (facades are
 * mounted under /gateway in the single app).
 */
class ContractParityTest {

    static Stream<Arguments> facades() {
        return Stream.of(
            Arguments.of(OrderApi.class, OrdersFacade.class),
            Arguments.of(TransferApi.class, TransfersFacade.class),
            Arguments.of(ChainStatusApi.class, ChainStatusFacade.class)
        );
    }

    @ParameterizedTest
    @MethodSource("facades")
    void facadeImplementsContract(Class<?> contract, Class<?> facade) {
        assertThat(contract).isInterface();
        assertThat(facade.getInterfaces()).contains(contract);
    }

    @ParameterizedTest
    @MethodSource("facades")
    void everyContractMethodHasAnExchangeMapping(Class<?> contract, Class<?> facade) {
        for (var method : contract.getDeclaredMethods()) {
            HttpExchange exchange =
                AnnotatedElementUtils.findMergedAnnotation(method, HttpExchange.class);
            assertThat(exchange)
                .as("%s.%s must declare an @*Exchange mapping", contract.getSimpleName(), method.getName())
                .isNotNull();
        }
    }

    @ParameterizedTest
    @MethodSource("facades")
    void contractBasePathMatchesFacadeMapping(Class<?> contract, Class<?> facade) {
        HttpExchange contractPath = contract.getAnnotation(HttpExchange.class);
        RequestMapping facadePath = facade.getAnnotation(RequestMapping.class);

        assertThat(contractPath).isNotNull();
        assertThat(facadePath).isNotNull();
        assertThat(facadePath.value()[0]).endsWith(contractPath.value());
    }
}
