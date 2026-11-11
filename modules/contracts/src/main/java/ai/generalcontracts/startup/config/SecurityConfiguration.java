package ai.generalcontracts.startup.config;

import ai.generalcontracts.startup.config.filters.ApplicationX509AuthenticationFilter;
import ai.generalcontracts.startup.config.filters.CipherValidationFilter;
import ai.generalcontracts.startup.config.filters.ClientCertificateFilter;
import ai.generalcontracts.startup.observability.SecurityAuditLogger;
import ai.generalcontracts.startup.security.KeycloakJwtAuthenticationConverter;
import ai.generalcontracts.startup.util.JWTDecode;
import ai.generalcontracts.startup.util.JwtTokenUtility;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.lang.Nullable;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.context.NullSecurityContextRepository;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.header.writers.StaticHeadersWriter;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.security.KeyPair;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

import static ai.generalcontracts.startup.util.JWTDecode.jwtValidators;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity(prePostEnabled = true)
public class SecurityConfiguration {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfiguration.class);

    private static final String DEV_TOKEN_SUBJECT = "local-dev-all-endpoints";

    // Key id stamped on the locally-minted development token so it is
    // resolvable through the same kid-based JWK path as realm tokens.
    private static final String DEV_TOKEN_KEY_ID = "workslate-local-dev";

    private static final String CSP =
            "default-src 'none'; base-uri 'none'; frame-ancestors 'none'";

    // The static /swagger-ui/index.html page pulls swagger-ui and autocomplete
    // assets from CDNs and uses inline <script>/<style> blocks; every other
    // route keeps the strict policy above.
    private static final String SWAGGER_UI_CSP =
            "default-src 'none'; base-uri 'none'; frame-ancestors 'none'; "
            + "script-src 'unsafe-inline' https://unpkg.com https://cdn.jsdelivr.net; "
            + "style-src 'unsafe-inline' https://unpkg.com https://cdn.jsdelivr.net "
            + "https://fonts.googleapis.com; "
            + "font-src https://fonts.gstatic.com; "
            + "img-src 'self' data:; connect-src 'self'";

    private final JWTDecode jwtDecode;
    private final ConfigProperties configProperties;
    private final ClientConfiguration.WrapperTrustManager wrapperTrustManager;

    @Value("${spring.profiles.active:}")
    private String activeProfile;

    @Value("${server.ssl.enabled:false}")
    private boolean sslEnabled;

    @Value("${keycloak.realm:workslate}")
    private String keycloakRealm;

    public SecurityConfiguration(
            JWTDecode jwtDecode,
            ConfigProperties configProperties,
            @Nullable ClientConfiguration.WrapperTrustManager wrapperTrustManager
    ) {
        this.jwtDecode = jwtDecode;
        this.configProperties = configProperties;
        this.wrapperTrustManager = wrapperTrustManager;
    }

    private boolean isNotProdProfile() {
        return !activeProfile.contains("prod");
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            SecurityAuditLogger auditLogger,
            KeycloakJwtAuthenticationConverter keycloakJwtAuthenticationConverter,
            CorsConfigurationSource corsConfigurationSource
    ) throws Exception {
        AuthenticationEntryPoint safeEntryPoint = (request, response, exception) -> {
            auditLogger.authenticationDenied(request);
            response.setStatus(401);
            response.setContentType("application/json");
            // RFC 6750 challenge; carries the realm name only — never token,
            // key, or exception details.
            response.setHeader("WWW-Authenticate", "Bearer realm=\"" + keycloakRealm + "\"");
            response.getWriter().write("{\"error\":\"unauthorized\"}");
        };
        AccessDeniedHandler safeDeniedHandler = (request, response, exception) -> {
            auditLogger.authorizationDenied(request);
            response.setStatus(403);
            response.setContentType("application/json");
            response.getWriter().write("{\"error\":\"forbidden\"}");
        };

        http
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, "/actuator/health", "/actuator/health/**").permitAll()
                        .requestMatchers("/actuator/**").access(jwtDecode.audited("SCOPE_OPS_READ", auditLogger))
                        .requestMatchers(HttpMethod.GET, "/api/orders").access(jwtDecode.audited("SCOPE_ORDER_READ", auditLogger))
                        .requestMatchers(HttpMethod.POST, "/api/orders").access(jwtDecode.audited("SCOPE_ORDER_WRITE", auditLogger))
                        .requestMatchers(HttpMethod.GET, "/api/chain/status").access(jwtDecode.audited("SCOPE_CHAIN_STATUS_READ", auditLogger))
                        .requestMatchers(HttpMethod.POST, "/api/transfers").access(SecurityConfiguration::isJwtPrincipal)
                        .requestMatchers(HttpMethod.GET, "/api/transfers/*").access(SecurityConfiguration::isJwtPrincipal)
                        // Keycloak role policy: realm or client roles converted
                        // to ROLE_USER/ROLE_ADMIN by KeycloakJwtAuthenticationConverter.
                        .requestMatchers("/api/user/**").access(jwtDecode.audited("ROLE_USER", auditLogger))
                        .requestMatchers("/api/admin/**").access(jwtDecode.audited("ROLE_ADMIN", auditLogger))
                        .requestMatchers("/v3/api-docs/**", "/api/v3/api-docs/**",
                                "/swagger-ui.html", "/swagger-ui/**", "/webjars/**")
                        .permitAll()
                        // Token issuance authenticates clients itself via HTTP
                        // Basic inside the endpoint; the bearer chain does not
                        // apply to credential presentation.
                        .requestMatchers(HttpMethod.POST, "/api/auth/getAccessToken").permitAll()
                        .requestMatchers("/error").denyAll()
                        // Deny-by-default is kept: new route families get explicit
                        // matchers above rather than an authenticated fallthrough.
                        .anyRequest().denyAll()
                )
                .cors(cors -> cors.configurationSource(corsConfigurationSource))
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .requestCache(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(safeEntryPoint)
                        .accessDeniedHandler(safeDeniedHandler))
                .oauth2ResourceServer(resourceServer -> resourceServer
                        .authenticationEntryPoint(safeEntryPoint)
                        .accessDeniedHandler(safeDeniedHandler)
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(keycloakJwtAuthenticationConverter)))
                .headers(headers -> headers
                        .contentTypeOptions(Customizer.withDefaults())
                        .frameOptions(frame -> frame.deny())
                        .referrerPolicy(referrer -> referrer.policy(ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .addHeaderWriter((request, response) -> response.setHeader(
                                "Content-Security-Policy",
                                request.getRequestURI().startsWith("/swagger-ui/")
                                        ? SWAGGER_UI_CSP
                                        : CSP))
                        .addHeaderWriter(new StaticHeadersWriter(
                                "Permissions-Policy",
                                "camera=(), microphone=(), geolocation=()"
                        )));

        if (sslEnabled) {
            http.redirectToHttps(Customizer.withDefaults());
        }
        // The mTLS gate runs after bearer authentication so an authenticated
        // protected request without a TLS-verified client certificate is denied.
        http.addFilterAfter(
                new ClientCertificateFilter(auditLogger),
                BearerTokenAuthenticationFilter.class
        );
        http.x509(x509 -> x509
                .subjectPrincipalRegex("CN=(.*?)(?:,|$)")
                .x509AuthenticationFilter(new ApplicationX509AuthenticationFilter(wrapperTrustManager, configProperties.getSsl().isSslBundleEnabled()))
        );
        http.addFilterAfter(new CipherValidationFilter(), BearerTokenAuthenticationFilter.class);

        return http.build();
    }

    private static AuthorizationDecision isJwtPrincipal(
            Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context
    ) {
        Authentication current = authentication.get();
        return new AuthorizationDecision(current instanceof JwtAuthenticationToken && current.isAuthenticated());
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource(
            @Value("${app.security.cors.allowed-origins:}") List<String> allowedOrigins,
            @Value("${app.security.cors.allowed-methods:GET,POST}") List<String> allowedMethods,
            @Value("${app.security.cors.allowed-headers:Authorization,Content-Type}") List<String> allowedHeaders,
            @Value("${app.security.cors.allow-credentials:false}") boolean allowCredentials,
            @Value("${app.security.cors.max-age-seconds:3600}") long maxAgeSeconds
    ) {
        List<String> origins = allowedOrigins.stream().filter(StringUtils::hasText).toList();
        List<String> headers = allowedHeaders.stream().filter(StringUtils::hasText).toList();
        if (allowCredentials && (origins.contains("*") || headers.contains("*"))) {
            throw new IllegalStateException(
                    "CORS wildcard origins or headers cannot be combined with credentials");
        }
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(allowedMethods);
        configuration.setAllowedHeaders(headers);
        configuration.setAllowCredentials(allowCredentials);
        configuration.setMaxAge(maxAgeSeconds);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", configuration);
        return source;
    }

    /**
     * RSA pair backing local token minting and validation. Tokens produced by
     * {@link JwtTokenUtility} with this pair's private half verify against the
     * same public half in {@link #jwtDecoder} — one signature key for both
     * generation and validation in the application.
     */
    @Bean
    public KeyPair localJwtKeyPair() {
        return JwtTokenUtility.generateKeyPair();
    }

    @Bean
    public JwtDecoder jwtDecoder(
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuer,
            @Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri:}") String jwkSetUri,
            @Value("${app.security.jwt.audience:}") String audience,
            KeyPair localJwtKeyPair
    ) {
        if (issuer.isBlank() || audience.isBlank()) {
            return token -> {
                throw new BadJwtException("JWT validation is not configured");
            };
        }

        // Deferred until the first token is decoded: the application starts
        // without contacting Keycloak's OIDC discovery or JWK endpoints.
        // jwk-set-uri covers deployments where the issuer's front-channel URL
        // differs from the address this service can reach.
        JwtDecoder realmDecoder =
                new LazyJwtDecoder(() -> buildNimbusDecoder(issuer, jwkSetUri, audience));
        if (!isNotProdProfile()) {
            return realmDecoder;
        }

        // Non-prod only: tokens minted by JwtTokenUtility with this instance's
        // key pair verify with the same public key; realm-issued tokens fall
        // through to the issuer's JWKS document unchanged.
        JwtDecoder localDecoder = JwtTokenUtility.localJwtDecoder(
                (RSAPublicKey) localJwtKeyPair.getPublic(), issuer, audience);
        return token -> {
            try {
                return localDecoder.decode(token);
            } catch (JwtException localFailure) {
                return realmDecoder.decode(token);
            }
        };
    }

    /**
     * Non-prod convenience: mints a ready-to-use bearer token signed by the
     * same {@link #localJwtKeyPair} the decoder validates against, so the
     * logged token exercises every protected route without a live Keycloak.
     */
    @Bean
    public ApplicationRunner localDevTokenLogger(
            KeyPair localJwtKeyPair,
            @Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri:}") String issuer,
            @Value("${app.security.jwt.audience:}") String audience
    ) {
        return args -> {
            if (!isNotProdProfile() || issuer.isBlank() || audience.isBlank()) {
                return;
            }
            String token = JwtTokenUtility.generateToken(
                    (RSAPrivateKey) localJwtKeyPair.getPrivate(),
                    JwtTokenUtility.allEndpointsSpec(issuer, audience, DEV_TOKEN_SUBJECT, DEV_TOKEN_KEY_ID));
            log.info("Local development JWT ({}h TTL, all protected routes): {}",
                    JwtTokenUtility.ALL_ENDPOINTS_TTL.toHours(), token);
        };
    }

    // Package-private: JwkSetUriValidationTest exercises this exact builder —
    // jwk-set-uri selection and the shared jwtValidators chain — against an
    // in-process JWKS endpoint instead of duplicating the wiring.
    static NimbusJwtDecoder buildNimbusDecoder(String issuer, String jwkSetUri, String audience) {
        NimbusJwtDecoder decoder = jwkSetUri.isBlank()
                ? NimbusJwtDecoder.withIssuerLocation(issuer).build()
                : NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
        decoder.setJwtValidator(jwtValidators(issuer, audience));
        return decoder;
    }

    private static final class LazyJwtDecoder implements JwtDecoder {
        private final Supplier<NimbusJwtDecoder> decoderSupplier;
        private final AtomicReference<NimbusJwtDecoder> resolved = new AtomicReference<>();

        private LazyJwtDecoder(Supplier<NimbusJwtDecoder> decoderSupplier) {
            this.decoderSupplier = decoderSupplier;
        }

        @Override
        public Jwt decode(String token) throws JwtException {
            NimbusJwtDecoder decoder = resolved.get();
            if (decoder == null) {
                try {
                    decoder = decoderSupplier.get();
                } catch (RuntimeException e) {
                    throw new BadJwtException("JWT decoder could not be initialized", e);
                }
                resolved.compareAndSet(null, decoder);
                decoder = resolved.get();
            }
            return decoder.decode(token);
        }
    }
}
