package be.transcode.morningdeck.server.mcp.oauth;

import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2TokenRevocationAuthenticationToken;

/**
 * Lets an app disconnect itself, by revoking any of its tokens (RFC 7009).
 * The provider of Spring cannot be used, because it compares tokens with the stored hashes.
 */
@RequiredArgsConstructor
class TokenRevocationProvider implements AuthenticationProvider {

    private final AuthorizationStore authorizationStore;

    @Override
    public Authentication authenticate(Authentication authentication) {
        var revocation = (OAuth2TokenRevocationAuthenticationToken) authentication;
        if (!(revocation.getPrincipal() instanceof OAuth2ClientAuthenticationToken client) || !client.isAuthenticated()) {
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
        }
        OAuth2Authorization authorization = authorizationStore.findByToken(revocation.getToken(), OAuth2TokenType.ACCESS_TOKEN);
        if (authorization == null) {
            authorization = authorizationStore.findByToken(revocation.getToken(), OAuth2TokenType.REFRESH_TOKEN);
        }
        // An unknown token is a success: it does not work, which is what the app wants
        if (authorization != null) {
            if (!authorization.getRegisteredClientId().equals(client.getRegisteredClient().getId())) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
            }
            authorizationStore.remove(authorization);
        }
        return revocation;
    }

    @Override
    public boolean supports(Class<?> authentication) {
        return OAuth2TokenRevocationAuthenticationToken.class.isAssignableFrom(authentication);
    }
}
