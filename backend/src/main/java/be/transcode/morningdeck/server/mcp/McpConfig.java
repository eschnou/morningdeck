package be.transcode.morningdeck.server.mcp;

import be.transcode.morningdeck.server.core.service.UserService;
import be.transcode.morningdeck.server.mcp.oauth.AuthorizationStore;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

/** Security of the MCP endpoint: only access tokens of the MCP authorization server are accepted. */
@Configuration
@EnableConfigurationProperties(McpProperties.class)
public class McpConfig {

    @Bean
    @Order(1)
    @ConditionalOnMcpEnabled
    public SecurityFilterChain mcpFilterChain(HttpSecurity http, McpProperties properties,
                                              AuthorizationStore authorizationStore, UserService userService) throws Exception {
        AuthenticationEntryPoint entryPoint = entryPoint(properties);
        return http
                .securityMatcher(McpProperties.ENDPOINT, McpProperties.RESOURCE_METADATA_PATH,
                        McpProperties.RESOURCE_METADATA_PATH + McpProperties.ENDPOINT)
                // Agents are not web pages. Without CORS headers, browsers keep other sites away
                .cors(cors -> cors.disable())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.GET, McpProperties.RESOURCE_METADATA_PATH + "/**").permitAll()
                        .anyRequest().hasAuthority("SCOPE_" + McpProperties.SCOPE))
                .oauth2ResourceServer(server -> server
                        .opaqueToken(token -> token.introspector(new AccessTokenIntrospector(authorizationStore, userService)))
                        .authenticationEntryPoint(entryPoint)
                        .protectedResourceMetadata(metadata -> metadata.protectedResourceMetadataCustomizer(resource -> resource
                                .resource(properties.resourceUrl())
                                .resourceName("Morning Deck")
                                .authorizationServer(properties.baseUrl())
                                .scope(McpProperties.SCOPE)
                                .claims(claims -> claims.remove("tls_client_certificate_bound_access_tokens")))))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(entryPoint))
                .build();
    }

    /** Tells the app where to get access (RFC 9728) and which scope to ask for. */
    private static AuthenticationEntryPoint entryPoint(McpProperties properties) {
        String challenge = "Bearer resource_metadata=\"%s\", scope=\"%s\"".formatted(
                properties.baseUrl() + McpProperties.RESOURCE_METADATA_PATH + McpProperties.ENDPOINT, McpProperties.SCOPE);
        return (request, response, exception) -> {
            boolean invalidToken = exception instanceof OAuth2AuthenticationException;
            response.setHeader(HttpHeaders.WWW_AUTHENTICATE,
                    invalidToken ? challenge + ", error=\"invalid_token\"" : challenge);
            response.setStatus(401);
        };
    }
}
