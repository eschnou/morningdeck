package be.transcode.morningdeck.server.mcp.oauth;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.authentication.AuthenticationConverter;

/**
 * Lets apps without a secret refresh and revoke their tokens. Spring only identifies them when they exchange
 * an authorization code. These requests need no further proof than the token itself, which is replaced at each use.
 */
final class PublicClientAuthentication {

    private PublicClientAuthentication() {
    }

    static class Converter implements AuthenticationConverter {

        @Override
        public Authentication convert(HttpServletRequest request) {
            boolean refresh = AuthorizationGrantType.REFRESH_TOKEN.getValue()
                    .equals(request.getParameter(OAuth2ParameterNames.GRANT_TYPE));
            boolean revoke = request.getRequestURI().endsWith("/oauth2/revoke");
            String[] clientIds = request.getParameterValues(OAuth2ParameterNames.CLIENT_ID);
            if (!(refresh || revoke) || clientIds == null || clientIds.length != 1
                    || request.getParameter(OAuth2ParameterNames.CLIENT_SECRET) != null
                    || request.getHeader(HttpHeaders.AUTHORIZATION) != null) {
                return null;
            }
            return new Token(clientIds[0]);
        }
    }

    @RequiredArgsConstructor
    static class Provider implements AuthenticationProvider {

        private final RegisteredClientRepository clientRepository;

        @Override
        public Authentication authenticate(Authentication authentication) {
            RegisteredClient client = clientRepository.findByClientId(authentication.getName());
            if (client == null || !client.getClientAuthenticationMethods().contains(ClientAuthenticationMethod.NONE)) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
            }
            return new OAuth2ClientAuthenticationToken(client, ClientAuthenticationMethod.NONE, null);
        }

        @Override
        public boolean supports(Class<?> authentication) {
            return Token.class.isAssignableFrom(authentication);
        }
    }

    private static class Token extends OAuth2ClientAuthenticationToken {
        Token(String clientId) {
            super(clientId, ClientAuthenticationMethod.NONE, null, null);
        }
    }
}
