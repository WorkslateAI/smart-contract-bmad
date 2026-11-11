package ai.generalcontracts.gateway;

import static org.assertj.core.api.Assertions.assertThat;

import ai.generalcontracts.contracts.AccessTokenApi;
import ai.generalcontracts.contracts.ChainStatusApi;
import ai.generalcontracts.contracts.OrderApi;
import ai.generalcontracts.contracts.TransferApi;
import ai.generalcontracts.gateway.controller.AccessTokenFacade;
import ai.generalcontracts.gateway.controller.ChainStatusFacade;
import ai.generalcontracts.gateway.controller.OrdersFacade;
import ai.generalcontracts.gateway.controller.TransfersFacade;
import java.lang.reflect.Method;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.service.annotation.HttpExchange;

/**
 * Confirms every facade implements its contract interface, every contract
 * method carries a (merged) @HttpExchange method mapping, and every facade
 * method's effective mapping (its own @*Mapping annotation under the base
 * path inherited from the contract's type-level @HttpExchange, which
 * RequestMappingHandlerMapping treats as a mapping) matches the contract —
 * the contract is the only public entry point.
 */
class ContractParityTest {

    static Stream<Arguments> facades() {
        return Stream.of(
            Arguments.of(AccessTokenApi.class, AccessTokenFacade.class),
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
    void contractBasePathIsInheritedByFacade(Class<?> contract, Class<?> facade) {
        HttpExchange contractPath = contract.getAnnotation(HttpExchange.class);
        // findMergedAnnotation traverses implemented interfaces, mirroring
        // RequestMappingHandlerMapping: the facade inherits the contract's
        // type-level @HttpExchange as its base path (no @RequestMapping
        // redeclaration on the facade).
        HttpExchange facadePath =
            AnnotatedElementUtils.findMergedAnnotation(facade, HttpExchange.class);

        assertThat(contractPath).isNotNull();
        assertThat(facadePath).isNotNull();
        assertThat(facadePath.value()).isEqualTo(contractPath.value());
    }

    @ParameterizedTest
    @MethodSource("facades")
    void everyFacadeMethodCallMatchesTheContractMapping(Class<?> contract, Class<?> facade)
        throws Exception {
        for (Method contractMethod : contract.getDeclaredMethods()) {
            HttpExchange exchange =
                AnnotatedElementUtils.findMergedAnnotation(contractMethod, HttpExchange.class);
            assertThat(exchange).as("%s.%s", contract.getSimpleName(), contractMethod.getName())
                .isNotNull();

            Method facadeMethod = facade.getMethod(contractMethod.getName(),
                contractMethod.getParameterTypes());
            RequestMapping facadeMapping =
                AnnotatedElementUtils.findMergedAnnotation(facadeMethod, RequestMapping.class);
            assertThat(facadeMapping)
                .as("%s.%s must expose a web mapping", facade.getSimpleName(), facadeMethod.getName())
                .isNotNull();

            assertThat(facadeMapping.method())
                .as("%s.%s HTTP verb", facade.getSimpleName(), facadeMethod.getName())
                .extracting(RequestMethod::name)
                .containsExactlyInAnyOrder(exchange.method());
            String facadePath = facadeMapping.value().length > 0
                ? facadeMapping.value()[0]
                : facadeMapping.path().length > 0 ? facadeMapping.path()[0] : "";
            assertThat(facadePath)
                .as("%s.%s path", facade.getSimpleName(), facadeMethod.getName())
                .isEqualTo(exchange.value());
        }
    }
}
