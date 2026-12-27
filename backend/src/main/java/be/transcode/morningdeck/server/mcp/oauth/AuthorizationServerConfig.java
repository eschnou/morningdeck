package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.config.AppConfig;
import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import be.transcode.morningdeck.server.mcp.McpProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.web.servlet.ServletContextInitializer;
import org.springframework.cache.concurrent.ConcurrentMapCache;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationServerMetadata;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2RefreshTokenAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2RefreshTokenAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenSingleUseRegistry;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter.ReferrerPolicy;
import org.springframework.security.web.savedrequest.DefaultSavedRequest;
import org.springframework.security.web.savedrequest.HttpSessionRequestCache;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;

import java.util.List;

/**
 * OAuth 2.1 authorization server for MCP clients: an app gets access to the news of a user
 * after the user signed in here and approved it.
 */
@Configuration
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class AuthorizationServerConfig {

    private static final String CONTENT_SECURITY_POLICY =
            "default-src 'none'; style-src 'unsafe-inline'; base-uri 'none'; frame-ancestors 'none'";

    private final McpProperties properties;
    private final AppConfig appConfig;
    private final ClientRepository clientRepository;
    private final AuthorizationStore authorizationStore;

    @Bean
    public AuthorizationServerSettings authorizationServerSettings() {
        return AuthorizationServerSettings.builder().issuer(properties.baseUrl()).build();
    }

    @Bean
    public OAuth2AuthorizationConsentService authorizationConsentService() {
        return new NoRememberedConsent();
    }

    /** Also protects the session cookie when a proxy handles https and does not say so. */
    @Bean
    public ServletContextInitializer secureSessionCookie() {
        return servletContext -> servletContext.getSessionCookieConfig().setSecure(properties.baseUrl().startsWith("https://"));
    }

    @Bean
    @Order(2)
    public SecurityFilterChain authorizationServerFilterChain(HttpSecurity http,
                                                              AuthenticationProvider authenticationProvider) throws Exception {
        AuthorizationResponseHandler responseHandler = new AuthorizationResponseHandler(properties);
        return http
                .securityMatcher("/oauth2/**", "/.well-known/**")
                .oauth2AuthorizationServer(server -> server
                        .registeredClientRepository(clientRepository)
                        .authorizationService(authorizationStore)
                        .tokenGenerator(new TokenGenerator(properties))
                        .clientAuthentication(client -> client
                                .authenticationConverter(new PublicClientAuthentication.Converter())
                                .authenticationProvider(new PublicClientAuthentication.Provider(clientRepository)))
                        .authorizationEndpoint(endpoint -> endpoint
                                .authorizationRequestConverter(new AuthorizationRequestRules.Converter())
                                .authorizationCodeRequestAuthenticationValidator(
                                        new AuthorizationRequestRules.Validator(properties))
                                .authenticationProviders(AuthorizationServerConfig::alwaysRequireConsent)
                                .consentPage(properties.baseUrl() + OAuthPagesController.CONSENT_PATH)
                                .authorizationResponseHandler(responseHandler)
                                .errorResponseHandler(responseHandler))
                        .tokenEndpoint(endpoint -> endpoint.authenticationProviders(this::trackRefreshTokens))
                        .tokenRevocationEndpoint(endpoint -> endpoint
                                .authenticationProviders(providers -> {
                                    providers.clear();
                                    providers.add(new TokenRevocationProvider(authorizationStore));
                                }))
                        .authorizationServerMetadataEndpoint(endpoint -> endpoint
                                .authorizationServerMetadataCustomizer(this::describeServer)))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(OAuthPagesController.LOGIN_PATH, OAuthPagesController.ERROR_PATH).permitAll()
                        .requestMatchers(HttpMethod.POST, ClientRegistrationController.PATH).permitAll()
                        // Not needed: the MCP server checks the tokens itself
                        .requestMatchers("/oauth2/introspect").denyAll()
                        .anyRequest().authenticated())
                // The CORS rules of the web application would refuse the forms of the pages
                .cors(cors -> cors.disable())
                .csrf(csrf -> csrf.ignoringRequestMatchers(ClientRegistrationController.PATH))
                .authenticationProvider(authenticationProvider)
                .formLogin(form -> form
                        .loginPage(OAuthPagesController.LOGIN_PATH)
                        .successHandler(continueAuthorization())
                        .failureHandler((request, response, exception) ->
                                response.sendRedirect(properties.baseUrl() + OAuthPagesController.LOGIN_PATH + "?error")))
                .exceptionHandling(exceptions -> exceptions
                        // Clients probe several metadata addresses, and expect 404 for those that do not exist
                        .defaultAuthenticationEntryPointFor(new HttpStatusEntryPoint(HttpStatus.NOT_FOUND),
                                PathPatternRequestMatcher.withDefaults().matcher("/.well-known/**"))
                        .defaultAuthenticationEntryPointFor(
                                new LoginUrlAuthenticationEntryPoint(properties.baseUrl() + OAuthPagesController.LOGIN_PATH),
                                PathPatternRequestMatcher.withDefaults().matcher("/oauth2/**")))
                .headers(headers -> headers
                        .contentSecurityPolicy(policy -> policy.policyDirectives(CONTENT_SECURITY_POLICY))
                        .referrerPolicy(referrer -> referrer.policy(
                                ReferrerPolicy.SAME_ORIGIN)))
                .build();
    }

    private static void alwaysRequireConsent(List<AuthenticationProvider> providers) {
        providers.stream()
                .filter(OAuth2AuthorizationCodeRequestAuthenticationProvider.class::isInstance)
                .map(OAuth2AuthorizationCodeRequestAuthenticationProvider.class::cast)
                .forEach(provider -> provider.setAuthorizationConsentRequired(context -> true));
    }

    private void trackRefreshTokens(List<AuthenticationProvider> providers) {
        providers.replaceAll(provider -> {
            if (provider instanceof OAuth2RefreshTokenAuthenticationProvider refreshProvider) {
                refreshProvider.setTokenSingleUseRegistry(new OAuth2TokenSingleUseRegistry(new ConcurrentUseCache()));
                return new TrackingRefreshTokenProvider(refreshProvider, authorizationStore);
            }
            return provider;
        });
    }

    private void describeServer(OAuth2AuthorizationServerMetadata.Builder metadata) {
        metadata.clientRegistrationEndpoint(properties.baseUrl() + ClientRegistrationController.PATH)
                .scope(McpProperties.SCOPE)
                .claim("client_id_metadata_document_supported", true)
                .claim("authorization_response_iss_parameter_supported", true)
                .claims(claims -> {
                    claims.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
                    List<String> methods = List.of("none", "client_secret_basic", "client_secret_post");
                    claims.put("token_endpoint_auth_methods_supported", methods);
                    claims.put("revocation_endpoint_auth_methods_supported", methods);
                    // Offered by Spring, but not used here
                    List.of("jwks_uri", "introspection_endpoint", "introspection_endpoint_auth_methods_supported",
                            "tls_client_certificate_bound_access_tokens", "dpop_signing_alg_values_supported")
                            .forEach(claims::remove);
                });
    }

    /** Goes back to the authorization request that required the sign-in, at the public address of this server. */
    private AuthenticationSuccessHandler continueAuthorization() {
        HttpSessionRequestCache requestCache = new HttpSessionRequestCache();
        return (HttpServletRequest request, HttpServletResponse response, Authentication authentication) -> {
            if (requestCache.getRequest(request, response) instanceof DefaultSavedRequest saved) {
                requestCache.removeRequest(request, response);
                String query = saved.getQueryString() == null ? "" : "?" + saved.getQueryString();
                response.sendRedirect(properties.baseUrl() + saved.getRequestURI() + query);
            } else {
                response.sendRedirect(appConfig.getRootUrl());
            }
        };
    }

    /** Records which refresh tokens were exchanged, see {@link AuthorizationStore}. */
    @RequiredArgsConstructor
    private static class TrackingRefreshTokenProvider implements AuthenticationProvider {

        private final OAuth2RefreshTokenAuthenticationProvider delegate;
        private final AuthorizationStore authorizationStore;

        @Override
        public Authentication authenticate(Authentication authentication) {
            Authentication result = delegate.authenticate(authentication);
            if (result != null) {
                authorizationStore.markRefreshTokenUsed(
                        ((OAuth2RefreshTokenAuthenticationToken) authentication).getRefreshToken());
            }
            return result;
        }

        @Override
        public boolean supports(Class<?> authentication) {
            return delegate.supports(authentication);
        }
    }

    /**
     * Refuses the second of two simultaneous refreshes, but keeps the first. By default, Spring revokes both,
     * which would disconnect apps that run several processes.
     */
    private static class ConcurrentUseCache extends ConcurrentMapCache {

        ConcurrentUseCache() {
            super("refresh-tokens-in-use");
        }

        @Override
        public ValueWrapper putIfAbsent(Object key, Object value) {
            return key.toString().startsWith("replayed:") ? null : super.putIfAbsent(key, value);
        }
    }
}
