package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.core.exception.ResourceNotFoundException;
import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;

/** The apps that users connected through MCP. */
@Slf4j
@Service
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class ConnectedAppService {

    private final JdbcTemplate jdbcTemplate;
    private final ClientRepository clientRepository;

    public List<ConnectedApp> list(String username) {
        return jdbcTemplate.query("""
                SELECT a.id, c.client_id, c.client_name, a.created_at, a.access_token_issued_at
                FROM oauth2_authorization a
                JOIN oauth2_registered_client c ON c.id = a.registered_client_id
                WHERE a.principal_name = ? AND a.refresh_token_expires_at > CURRENT_TIMESTAMP
                ORDER BY a.created_at DESC
                """, (row, index) -> new ConnectedApp(
                row.getString("id"),
                name(row.getString("client_id"), row.getString("client_name")),
                row.getObject("created_at", OffsetDateTime.class).toInstant(),
                row.getObject("access_token_issued_at", OffsetDateTime.class).toInstant()), username);
    }

    @Transactional
    public void disconnect(String username, String id) {
        int deleted = jdbcTemplate.update("DELETE FROM oauth2_authorization WHERE id = ? AND principal_name = ?", id, username);
        if (deleted == 0) {
            throw new ResourceNotFoundException("Connected app not found");
        }
        log.info("User {} disconnected app {}", username, id);
    }

    /** Removes expired connections, sign-ins that were not completed, and apps that nobody uses. */
    @Scheduled(cron = "0 30 3 * * *")
    @Transactional
    public void cleanUp() {
        int authorizations = jdbcTemplate.update("""
                DELETE FROM oauth2_authorization
                WHERE refresh_token_expires_at < CURRENT_TIMESTAMP
                   OR (refresh_token_value IS NULL AND created_at < CURRENT_TIMESTAMP - INTERVAL '1 day')
                """);
        int clients = clientRepository.deleteUnused(Duration.ofDays(1));
        log.info("Removed {} expired OAuth authorizations and {} unused OAuth clients", authorizations, clients);
    }

    /** Apps with a metadata document are named after its site, because the name in the document is not verified. */
    private static String name(String clientId, String clientName) {
        return ClientMetadataDocumentFetcher.isDocumentUrl(clientId)
                ? "%s (%s)".formatted(clientName, URI.create(clientId).getHost()) : clientName;
    }

    /** @param lastUsedAt when the app last renewed its access, which it does at least every hour while in use */
    public record ConnectedApp(String id, String name, Instant connectedAt, Instant lastUsedAt) {
    }
}
