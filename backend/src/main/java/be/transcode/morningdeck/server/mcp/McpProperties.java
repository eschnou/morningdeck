package be.transcode.morningdeck.server.mcp;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;

/**
 * Configuration of the MCP server.
 *
 * @param enabled whether the MCP server and its authorization server are available
 * @param baseUrl public address of this server: scheme, host and port only
 */
@ConfigurationProperties(prefix = "application.mcp")
public record McpProperties(boolean enabled, String baseUrl) {

    public static final String ENDPOINT = "/mcp";
    /** The only permission: read the news, briefs and sources of the user. */
    public static final String SCOPE = "news:read";
    public static final String RESOURCE_METADATA_PATH = "/.well-known/oauth-protected-resource";

    public McpProperties {
        baseUrl = baseUrl == null ? "" : baseUrl.trim().replaceAll("/+$", "");
        if (enabled) {
            validate(baseUrl);
        }
    }

    /** The address users give to their agent, which also identifies this server in OAuth requests. */
    public String resourceUrl() {
        return baseUrl + ENDPOINT;
    }

    private static void validate(String baseUrl) {
        URI uri;
        try {
            uri = URI.create(baseUrl);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("application.mcp.base-url is not a valid URL: " + baseUrl, e);
        }
        boolean http = "http".equals(uri.getScheme()) || "https".equals(uri.getScheme());
        if (!http || uri.getHost() == null || !uri.getRawPath().isEmpty() || uri.getRawQuery() != null
                || uri.getRawFragment() != null || uri.getRawUserInfo() != null) {
            throw new IllegalArgumentException(
                    "application.mcp.base-url must be an http(s) address without path, such as https://api.example.com, but was: "
                            + baseUrl);
        }
    }
}
