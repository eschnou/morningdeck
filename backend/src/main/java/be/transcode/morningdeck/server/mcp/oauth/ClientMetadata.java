package be.transcode.morningdeck.server.mcp.oauth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Set;

/**
 * What an app says about itself, when it registers (RFC 7591) or in its client metadata document.
 * Nothing in it is verified, except that the redirect URIs have an acceptable form.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ClientMetadata(
        @JsonProperty("client_id") String clientId,
        @JsonProperty("client_name") String clientName,
        @JsonProperty("redirect_uris") List<String> redirectUris,
        @JsonProperty("token_endpoint_auth_method") String tokenEndpointAuthMethod) {

    private static final int MAX_REDIRECT_URIS = 10;
    private static final int MAX_REDIRECT_URI_LENGTH = 500;
    private static final int MAX_NAME_LENGTH = 80;
    private static final Set<String> LOOPBACK_HOSTS = Set.of("localhost", "127.0.0.1", "[::1]");
    /** Schemes that a browser or the operating system handles itself, instead of opening an app. */
    private static final Set<String> FORBIDDEN_SCHEMES = Set.of(
            "javascript", "data", "vbscript", "file", "blob", "about", "view-source", "ftp", "ws", "wss", "mailto", "tel");

    /** The name without control and formatting characters, which could disguise it on the consent page. */
    public String displayName() {
        if (clientName == null) {
            return "Unnamed app";
        }
        String name = clientName.replaceAll("\\p{C}", "").replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) {
            return "Unnamed app";
        }
        return name.length() > MAX_NAME_LENGTH ? name.substring(0, MAX_NAME_LENGTH) + "…" : name;
    }

    public void validateRedirectUris() {
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw new InvalidClientMetadataException("invalid_redirect_uri", "redirect_uris is required");
        }
        if (redirectUris.size() > MAX_REDIRECT_URIS) {
            throw new InvalidClientMetadataException("invalid_redirect_uri",
                    "At most " + MAX_REDIRECT_URIS + " redirect_uris are allowed");
        }
        redirectUris.forEach(ClientMetadata::validateRedirectUri);
    }

    public static boolean isLoopbackHost(String host) {
        return host != null && LOOPBACK_HOSTS.contains(host.toLowerCase());
    }

    private static void validateRedirectUri(String value) {
        if (value == null || value.length() > MAX_REDIRECT_URI_LENGTH) {
            throw new InvalidClientMetadataException("invalid_redirect_uri", "Redirect URI is missing or too long");
        }
        URI uri;
        try {
            uri = new URI(value);
        } catch (URISyntaxException e) {
            throw new InvalidClientMetadataException("invalid_redirect_uri", "Redirect URI is not valid");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        // Redirect URIs are stored as a comma-separated list
        if (scheme.isEmpty() || uri.getRawFragment() != null || uri.getRawUserInfo() != null || value.contains(",")) {
            throw new InvalidClientMetadataException("invalid_redirect_uri",
                    "Redirect URI must be absolute, without fragment, credentials or comma");
        }
        boolean allowed = switch (scheme) {
            case "https" -> uri.getHost() != null;
            case "http" -> isLoopbackHost(uri.getHost());
            default -> !FORBIDDEN_SCHEMES.contains(scheme);
        };
        if (!allowed) {
            throw new InvalidClientMetadataException("invalid_redirect_uri",
                    "Redirect URI must use https, http on localhost, or the scheme of an app");
        }
    }
}
