package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.JdbcOAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

/**
 * Stores authorizations with their tokens hashed. An authorization is the connection between an app and a user.
 * <p>
 * Each refresh token is replaced when it is used. A replaced token still works for a minute, for apps that
 * lost the response or that refresh twice at the same time. Using it later means that two parties have
 * the token, so the connection is deleted.
 */
@Slf4j
@Component
@ConditionalOnMcpEnabled
public class AuthorizationStore implements OAuth2AuthorizationService {

    static final Duration REFRESH_GRACE_PERIOD = Duration.ofMinutes(1);
    private static final String HASH_PREFIX = "sha256:";

    private final JdbcTemplate jdbcTemplate;
    private final JdbcOAuth2AuthorizationService delegate;

    public AuthorizationStore(JdbcTemplate jdbcTemplate, ClientRepository clientRepository) {
        this.jdbcTemplate = jdbcTemplate;
        this.delegate = new JdbcOAuth2AuthorizationService(jdbcTemplate, clientRepository);
    }

    @Override
    @Transactional
    public void save(OAuth2Authorization authorization) {
        OAuth2Authorization.Token<OAuth2RefreshToken> refreshToken = authorization.getRefreshToken();
        if (refreshToken != null && refreshToken.isInvalidated()) {
            delegate.remove(authorization);
            return;
        }
        OAuth2Authorization hashed = hashTokens(authorization);
        rememberReplacedRefreshToken(hashed);
        delegate.save(hashed);
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        delegate.remove(authorization);
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    @Transactional
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
        if (tokenType != null && OAuth2ParameterNames.STATE.equals(tokenType.getValue())) {
            return delegate.findByToken(token, tokenType);
        }
        String hash = hash(token);
        OAuth2Authorization authorization = delegate.findByToken(hash, tokenType);
        if (authorization == null && OAuth2TokenType.REFRESH_TOKEN.equals(tokenType)) {
            return findByReplacedRefreshToken(hash);
        }
        return authorization;
    }

    /** Records that an app exchanged a refresh token: from now on it only works for the grace period. */
    public void markRefreshTokenUsed(String refreshToken) {
        jdbcTemplate.update("UPDATE oauth2_replaced_refresh_token SET used_at = ? WHERE token_hash = ? AND used_at IS NULL",
                OffsetDateTime.now(ZoneOffset.UTC), hash(refreshToken));
    }

    private void rememberReplacedRefreshToken(OAuth2Authorization authorization) {
        String current = authorization.getRefreshToken() == null
                ? null : authorization.getRefreshToken().getToken().getTokenValue();
        jdbcTemplate.update("""
                INSERT INTO oauth2_replaced_refresh_token (token_hash, authorization_id)
                SELECT refresh_token_value, id FROM oauth2_authorization
                WHERE id = ? AND refresh_token_value IS NOT NULL AND refresh_token_value <> ?
                ON CONFLICT DO NOTHING
                """, authorization.getId(), current == null ? "" : current);
    }

    private OAuth2Authorization findByReplacedRefreshToken(String hash) {
        List<ReplacedToken> tokens = jdbcTemplate.query(
                "SELECT authorization_id, used_at FROM oauth2_replaced_refresh_token WHERE token_hash = ?",
                (row, index) -> new ReplacedToken(row.getString(1), row.getObject(2, OffsetDateTime.class)), hash);
        if (tokens.isEmpty()) {
            return null;
        }
        ReplacedToken token = tokens.getFirst();
        OffsetDateTime graceStart = OffsetDateTime.now(ZoneOffset.UTC).minus(REFRESH_GRACE_PERIOD);
        if (token.usedAt() == null || token.usedAt().isAfter(graceStart)) {
            return delegate.findById(token.authorizationId());
        }
        log.warn("A refresh token of OAuth connection {} was used again: deleting the connection", token.authorizationId());
        jdbcTemplate.update("DELETE FROM oauth2_authorization WHERE id = ?", token.authorizationId());
        return null;
    }

    private static OAuth2Authorization hashTokens(OAuth2Authorization authorization) {
        OAuth2Authorization.Builder builder = OAuth2Authorization.from(authorization);
        OAuth2Authorization.Token<OAuth2AuthorizationCode> code = authorization.getToken(OAuth2AuthorizationCode.class);
        if (code != null && isPlain(code.getToken())) {
            OAuth2AuthorizationCode token = code.getToken();
            replace(builder, code, new OAuth2AuthorizationCode(
                    hash(token.getTokenValue()), token.getIssuedAt(), token.getExpiresAt()));
        }
        OAuth2Authorization.Token<OAuth2AccessToken> accessToken = authorization.getAccessToken();
        if (accessToken != null && isPlain(accessToken.getToken())) {
            OAuth2AccessToken token = accessToken.getToken();
            replace(builder, accessToken, new OAuth2AccessToken(token.getTokenType(),
                    hash(token.getTokenValue()), token.getIssuedAt(), token.getExpiresAt(), token.getScopes()));
        }
        OAuth2Authorization.Token<OAuth2RefreshToken> refreshToken = authorization.getRefreshToken();
        if (refreshToken != null && isPlain(refreshToken.getToken())) {
            OAuth2RefreshToken token = refreshToken.getToken();
            replace(builder, refreshToken, new OAuth2RefreshToken(
                    hash(token.getTokenValue()), token.getIssuedAt(), token.getExpiresAt()));
        }
        return builder.build();
    }

    private static <T extends OAuth2Token> void replace(OAuth2Authorization.Builder builder,
                                                        OAuth2Authorization.Token<T> current, T hashed) {
        builder.token(hashed, metadata -> metadata.putAll(current.getMetadata()));
    }

    /** Tokens of an authorization that was read from the database are already hashed. */
    private static boolean isPlain(OAuth2Token token) {
        return !token.getTokenValue().startsWith(HASH_PREFIX);
    }

    static String hash(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            return HASH_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private record ReplacedToken(String authorizationId, OffsetDateTime usedAt) {
    }
}
