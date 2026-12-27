package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.McpProperties;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.web.authentication.OAuth2AuthorizationCodeRequestAuthenticationConverter;
import org.springframework.security.web.authentication.AuthenticationConverter;
import org.springframework.web.util.UriComponentsBuilder;

import java.util.Set;
import java.util.function.Consumer;

/** How this server differs from Spring in handling the authorization requests of apps. */
final class AuthorizationRequestRules {

    private AuthorizationRequestRules() {
    }

    /**
     * There is a single permission, so every request is for that one, whatever the scopes the app asks for.
     * The response tells the app what it got.
     */
    static class Converter implements AuthenticationConverter {

        private final AuthenticationConverter delegate = new OAuth2AuthorizationCodeRequestAuthenticationConverter();

        @Override
        public Authentication convert(HttpServletRequest request) {
            if (!(delegate.convert(request) instanceof OAuth2AuthorizationCodeRequestAuthenticationToken token)) {
                return null;
            }
            return new OAuth2AuthorizationCodeRequestAuthenticationToken(token.getAuthorizationUri(), token.getClientId(),
                    (Authentication) token.getPrincipal(), token.getRedirectUri(), token.getState(),
                    Set.of(McpProperties.SCOPE), token.getAdditionalParameters());
        }
    }

    /**
     * Redirect URIs must match exactly, except for the port on the user's own computer, which apps choose when they
     * start. Spring only accepts that for IP addresses, but apps such as Claude Code use localhost.
     */
    @RequiredArgsConstructor
    static class Validator implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

        private final McpProperties properties;

        @Override
        public void accept(OAuth2AuthorizationCodeRequestAuthenticationContext context) {
            OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
            if (!isRegisteredLocalhostUri(request.getRedirectUri(), context.getRegisteredClient().getRedirectUris())) {
                OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR.accept(context);
            }
            OAuth2AuthorizationCodeRequestAuthenticationValidator.DEFAULT_SCOPE_VALIDATOR.accept(context);
            if (!TokenGenerator.isKnownResource(request.getAdditionalParameters(), properties)) {
                throw new OAuth2AuthorizationCodeRequestAuthenticationException(TokenGenerator.invalidTarget(), request);
            }
        }

        private static boolean isRegisteredLocalhostUri(String requested, Set<String> registered) {
            String withoutPort = localhostUriWithoutPort(requested);
            return withoutPort != null && registered.stream()
                    .anyMatch(uri -> withoutPort.equals(localhostUriWithoutPort(uri)));
        }

        /** The URI without its port, or null when it is not an http URI on localhost. */
        private static String localhostUriWithoutPort(String value) {
            if (value == null || !value.startsWith("http://localhost") || value.contains("#")) {
                return null;
            }
            try {
                UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(value);
                var parsed = uri.build();
                return "localhost".equals(parsed.getHost()) && parsed.getUserInfo() == null
                        ? uri.port(null).build().toUriString() : null;
            } catch (IllegalArgumentException e) {
                return null;
            }
        }
    }
}
