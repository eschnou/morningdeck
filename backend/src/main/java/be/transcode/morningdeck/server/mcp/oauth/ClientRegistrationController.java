package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import be.transcode.morningdeck.server.mcp.McpProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.Hidden;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.crypto.keygen.Base64StringKeyGenerator;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dynamic client registration (RFC 7591), open to any app. Registering gives no access:
 * a user still has to sign in and approve the app.
 */
@Hidden
@RestController
@ConditionalOnMcpEnabled
@RequiredArgsConstructor
public class ClientRegistrationController {

    static final String PATH = "/oauth2/register";

    private static final Base64StringKeyGenerator SECRET_GENERATOR =
            new Base64StringKeyGenerator(Base64.getUrlEncoder().withoutPadding(), 32);

    private final ClientRepository clientRepository;
    private final PasswordEncoder passwordEncoder;

    @PostMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Registration> register(@RequestBody ClientMetadata metadata) {
        ClientAuthenticationMethod method = authenticationMethod(metadata.tokenEndpointAuthMethod());
        String secret = method == ClientAuthenticationMethod.NONE ? null : SECRET_GENERATOR.generateKey();
        RegisteredClient client = clientRepository.register(metadata, method,
                secret == null ? null : passwordEncoder.encode(secret));

        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(new Registration(
                client.getClientId(),
                client.getClientIdIssuedAt().getEpochSecond(),
                secret,
                secret == null ? null : 0L,
                client.getClientName(),
                client.getRedirectUris(),
                client.getAuthorizationGrantTypes().stream().map(AuthorizationGrantType::getValue).toList(),
                List.of("code"),
                method.getValue(),
                McpProperties.SCOPE));
    }

    /** The default of RFC 7591 is client_secret_basic. */
    private static ClientAuthenticationMethod authenticationMethod(String requested) {
        if (requested == null) {
            return ClientAuthenticationMethod.CLIENT_SECRET_BASIC;
        }
        return switch (requested) {
            case "none" -> ClientAuthenticationMethod.NONE;
            case "client_secret_basic" -> ClientAuthenticationMethod.CLIENT_SECRET_BASIC;
            case "client_secret_post" -> ClientAuthenticationMethod.CLIENT_SECRET_POST;
            default -> throw new InvalidClientMetadataException("invalid_client_metadata",
                    "Unsupported token_endpoint_auth_method");
        };
    }

    @ExceptionHandler
    ResponseEntity<Map<String, String>> handleInvalidMetadata(InvalidClientMetadataException e) {
        HttpStatus status = "temporarily_unavailable".equals(e.getErrorCode())
                ? HttpStatus.SERVICE_UNAVAILABLE : HttpStatus.BAD_REQUEST;
        return ResponseEntity.status(status)
                .body(Map.of("error", e.getErrorCode(), "error_description", e.getMessage()));
    }

    @ExceptionHandler
    ResponseEntity<Map<String, String>> handleUnreadableBody(HttpMessageNotReadableException e) {
        return ResponseEntity.badRequest()
                .body(Map.of("error", "invalid_client_metadata", "error_description", "The body is not valid JSON"));
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Registration(
            @JsonProperty("client_id") String clientId,
            @JsonProperty("client_id_issued_at") long clientIdIssuedAt,
            @JsonProperty("client_secret") String clientSecret,
            @JsonProperty("client_secret_expires_at") Long clientSecretExpiresAt,
            @JsonProperty("client_name") String clientName,
            @JsonProperty("redirect_uris") Set<String> redirectUris,
            @JsonProperty("grant_types") List<String> grantTypes,
            @JsonProperty("response_types") List<String> responseTypes,
            @JsonProperty("token_endpoint_auth_method") String tokenEndpointAuthMethod,
            @JsonProperty("scope") String scope) {
    }
}
