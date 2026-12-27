package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import be.transcode.morningdeck.server.mcp.McpProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

/**
 * The apps known to the authorization server. There are two ways to become one:
 * registering (RFC 7591), or using the URL of a client metadata document as client ID.
 */
@Slf4j
@Component
@ConditionalOnMcpEnabled
public class ClientRepository implements RegisteredClientRepository {

    static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofHours(1);
    static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(90);
    /** Anyone can register an app, so the number of apps that no user has connected is limited. */
    static final int MAX_UNUSED_CLIENTS = 1000;
    private static final Duration METADATA_LIFETIME = Duration.ofHours(1);

    private final JdbcTemplate jdbcTemplate;
    private final JdbcRegisteredClientRepository delegate;
    private final ClientMetadataDocumentFetcher metadataFetcher;

    public ClientRepository(JdbcTemplate jdbcTemplate, ClientMetadataDocumentFetcher metadataFetcher) {
        this.jdbcTemplate = jdbcTemplate;
        this.delegate = new JdbcRegisteredClientRepository(jdbcTemplate);
        this.metadataFetcher = metadataFetcher;
    }

    @Override
    public void save(RegisteredClient client) {
        delegate.save(client);
    }

    @Override
    public RegisteredClient findById(String id) {
        return delegate.findById(id);
    }

    @Override
    public RegisteredClient findByClientId(String clientId) {
        return ClientMetadataDocumentFetcher.isDocumentUrl(clientId)
                ? findByMetadataDocument(clientId)
                : delegate.findByClientId(clientId);
    }

    /**
     * Registers an app.
     *
     * @param encodedSecret the encoded secret, or null for a public client
     */
    public RegisteredClient register(ClientMetadata metadata, ClientAuthenticationMethod authenticationMethod,
                                     String encodedSecret) {
        metadata.validateRedirectUris();
        requireCapacity();
        RegisteredClient.Builder client = newClient(UUID.randomUUID().toString(), UUID.randomUUID().toString(),
                metadata, authenticationMethod);
        if (encodedSecret != null) {
            client.clientSecret(encodedSecret);
        }
        RegisteredClient registered = client.build();
        delegate.save(registered);
        log.info("Registered OAuth client {} ({})", registered.getClientId(), registered.getClientName());
        return registered;
    }

    /** Deletes the apps that no user has connected, and that are older than the given age. */
    public int deleteUnused(Duration age) {
        return jdbcTemplate.update("""
                DELETE FROM oauth2_registered_client c
                WHERE c.client_id_issued_at < ?
                  AND NOT EXISTS (SELECT 1 FROM oauth2_authorization a WHERE a.registered_client_id = c.id)
                """, timestamp(Instant.now().minus(age)));
    }

    private RegisteredClient findByMetadataDocument(String clientId) {
        RegisteredClient known = delegate.findByClientId(clientId);
        if (known != null && isMetadataFresh(known)) {
            return known;
        }
        try {
            ClientMetadata metadata = metadataFetcher.fetch(clientId);
            if (known == null) {
                requireCapacity();
            }
            String id = UUID.nameUUIDFromBytes(clientId.getBytes(StandardCharsets.UTF_8)).toString();
            RegisteredClient client = newClient(id, clientId, metadata, ClientAuthenticationMethod.NONE).build();
            delegate.save(client);
            jdbcTemplate.update("UPDATE oauth2_registered_client SET metadata_fetched_at = ? WHERE id = ?",
                    timestamp(Instant.now()), id);
            return client;
        } catch (InvalidClientMetadataException e) {
            // Connected apps keep working while their document is unavailable
            log.warn("Cannot use the client metadata document {}: {}", clientId, e.getMessage());
            return known;
        } catch (DataAccessException | IllegalArgumentException e) {
            // Another request saved the same client in the meantime
            log.debug("Client {} was saved concurrently", clientId, e);
            return delegate.findByClientId(clientId);
        }
    }

    private boolean isMetadataFresh(RegisteredClient client) {
        OffsetDateTime fetchedAt = jdbcTemplate.queryForObject(
                "SELECT metadata_fetched_at FROM oauth2_registered_client WHERE id = ?", OffsetDateTime.class, client.getId());
        return fetchedAt != null && fetchedAt.toInstant().isAfter(Instant.now().minus(METADATA_LIFETIME));
    }

    private void requireCapacity() {
        if (countUnused() < MAX_UNUSED_CLIENTS) {
            return;
        }
        deleteUnused(Duration.ofHours(1));
        if (countUnused() >= MAX_UNUSED_CLIENTS) {
            log.error("Refusing new OAuth clients: {} clients are registered but not connected", MAX_UNUSED_CLIENTS);
            throw new InvalidClientMetadataException("temporarily_unavailable", "Too many registrations, try again later");
        }
    }

    private long countUnused() {
        Long count = jdbcTemplate.queryForObject("""
                SELECT count(*) FROM oauth2_registered_client c
                WHERE NOT EXISTS (SELECT 1 FROM oauth2_authorization a WHERE a.registered_client_id = c.id)
                """, Long.class);
        return count == null ? 0 : count;
    }

    private static RegisteredClient.Builder newClient(String id, String clientId, ClientMetadata metadata,
                                                      ClientAuthenticationMethod authenticationMethod) {
        return RegisteredClient.withId(id)
                .clientId(clientId)
                .clientIdIssuedAt(Instant.now())
                .clientName(metadata.displayName())
                .clientAuthenticationMethod(authenticationMethod)
                .authorizationGrantTypes(types -> types.addAll(
                        List.of(AuthorizationGrantType.AUTHORIZATION_CODE, AuthorizationGrantType.REFRESH_TOKEN)))
                .redirectUris(uris -> uris.addAll(metadata.redirectUris()))
                .scope(McpProperties.SCOPE)
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true).build())
                .tokenSettings(TokenSettings.builder()
                        .accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                        .accessTokenTimeToLive(ACCESS_TOKEN_LIFETIME)
                        .refreshTokenTimeToLive(REFRESH_TOKEN_LIFETIME)
                        .reuseRefreshTokens(false)
                        .build());
    }

    private static OffsetDateTime timestamp(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
