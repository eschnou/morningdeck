package be.transcode.morningdeck.server.mcp;

import be.transcode.morningdeck.server.core.model.User;
import be.transcode.morningdeck.server.core.service.UserService;
import be.transcode.morningdeck.server.mcp.oauth.AuthorizationStore;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticatedPrincipal;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.resource.introspection.BadOpaqueTokenException;
import org.springframework.security.oauth2.server.resource.introspection.OpaqueTokenIntrospector;

import java.util.Collection;
import java.util.Map;
import java.util.UUID;

/** Checks access tokens in the database, so that disconnecting an app or disabling a user has an immediate effect. */
@RequiredArgsConstructor
class AccessTokenIntrospector implements OpaqueTokenIntrospector {

    private final AuthorizationStore authorizationStore;
    private final UserService userService;

    @Override
    public OAuth2AuthenticatedPrincipal introspect(String token) {
        OAuth2Authorization authorization = authorizationStore.findByToken(token, OAuth2TokenType.ACCESS_TOKEN);
        if (authorization == null || !authorization.getAccessToken().isActive()) {
            throw new BadOpaqueTokenException("The access token is invalid or has expired");
        }
        OAuth2AccessToken accessToken = authorization.getAccessToken().getToken();
        return new McpUser(loadActiveUser(authorization.getPrincipalName()),
                accessToken.getScopes().stream()
                        .map(scope -> (GrantedAuthority) new SimpleGrantedAuthority("SCOPE_" + scope)).toList(),
                // Spring requires both dates to be present
                Map.of("iat", accessToken.getIssuedAt(), "exp", accessToken.getExpiresAt()));
    }

    private UUID loadActiveUser(String username) {
        try {
            userService.loadUserByUsername(username);
        } catch (AuthenticationException e) {
            throw new BadOpaqueTokenException("The user is not active", e);
        }
        User user = userService.getInternalUserByUsername(username);
        return user.getId();
    }

    /** The user who connected the app. */
    record McpUser(UUID userId, Collection<GrantedAuthority> authorities, Map<String, Object> attributes)
            implements OAuth2AuthenticatedPrincipal {

        @Override
        public String getName() {
            return userId.toString();
        }

        @Override
        public Map<String, Object> getAttributes() {
            return attributes;
        }

        @Override
        public Collection<? extends GrantedAuthority> getAuthorities() {
            return authorities;
        }
    }
}
