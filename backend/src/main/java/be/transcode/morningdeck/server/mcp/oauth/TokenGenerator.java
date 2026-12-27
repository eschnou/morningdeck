package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.McpProperties;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationGrantAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.token.OAuth2AccessTokenGenerator;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Generates random tokens. Unlike the generator of Spring, it also gives refresh tokens to apps without a secret,
 * which OAuth 2.1 allows because each refresh token is replaced when it is used.
 */
class TokenGenerator implements OAuth2TokenGenerator<OAuth2Token> {

    private final Base64StringKeyGenerator refreshTokens =
            new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), 96);
    private final OAuth2AccessTokenGenerator accessTokens = new OAuth2AccessTokenGenerator();
    private final McpProperties properties;

    TokenGenerator(McpProperties properties) {
        this.properties = properties;
        // Stored as JSON, for which Spring only accepts some types of lists
        accessTokens.setAccessTokenCustomizer(context ->
                context.getClaims().audience(new ArrayList<>(List.of(properties.resourceUrl()))));
    }

    @Override
    public OAuth2Token generate(OAuth2TokenContext context) {
        if (OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) {
            Instant issuedAt = Instant.now();
            return new OAuth2RefreshToken(refreshTokens.generateKey(), issuedAt,
                    issuedAt.plus(context.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive()));
        }
        if (OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType())
                && context.getAuthorizationGrant() instanceof OAuth2AuthorizationGrantAuthenticationToken grant) {
            requireKnownResource(grant.getAdditionalParameters());
        }
        return accessTokens.generate(context);
    }

    private void requireKnownResource(Map<String, Object> parameters) {
        if (!isKnownResource(parameters, properties)) {
            throw new OAuth2AuthenticationException(invalidTarget());
        }
    }

    /** Whether the requested resource (RFC 8707) is absent, or is this MCP server. */
    static boolean isKnownResource(Map<String, Object> parameters, McpProperties properties) {
        Object resource = parameters.get("resource");
        return resource == null || resource instanceof String url
                && (url.equals(properties.resourceUrl()) || url.equals(properties.resourceUrl() + "/"));
    }

    static OAuth2Error invalidTarget() {
        return new OAuth2Error("invalid_target", "The requested resource is not available on this server", null);
    }
}
