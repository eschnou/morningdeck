package be.transcode.morningdeck.server.mcp.oauth;

import be.transcode.morningdeck.server.mcp.ConditionalOnMcpEnabled;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.apache.hc.client5.http.classic.methods.HttpGet;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient;
import org.apache.hc.client5.http.impl.classic.HttpClients;
import org.apache.hc.client5.http.impl.io.PoolingHttpClientConnectionManagerBuilder;
import org.apache.hc.core5.http.ClassicHttpResponse;
import org.apache.hc.core5.util.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.time.Duration;

/**
 * Reads client metadata documents. Anyone can make the server read a URL this way, without signing in,
 * so it only connects to public addresses and never follows redirects.
 */
@Component
@ConditionalOnMcpEnabled
public class ClientMetadataDocumentFetcher {

    private static final int MAX_URL_LENGTH = 500;
    private static final int MAX_DOCUMENT_SIZE = 10_000;
    private static final Duration TIMEOUT = Duration.ofSeconds(4);

    private final ObjectMapper objectMapper;
    private final CloseableHttpClient httpClient;

    @Autowired
    public ClientMetadataDocumentFetcher(ObjectMapper objectMapper) {
        this(objectMapper, new PublicAddressResolver());
    }

    ClientMetadataDocumentFetcher(ObjectMapper objectMapper, DnsResolver dnsResolver) {
        this.objectMapper = objectMapper;
        Timeout timeout = Timeout.of(TIMEOUT);
        this.httpClient = HttpClients.custom()
                .setConnectionManager(PoolingHttpClientConnectionManagerBuilder.create()
                        // Checked when connecting, so that a host cannot change its address after the check
                        .setDnsResolver(dnsResolver)
                        .setDefaultConnectionConfig(ConnectionConfig.custom()
                                .setConnectTimeout(timeout).setSocketTimeout(timeout).build())
                        .build())
                .setDefaultRequestConfig(RequestConfig.custom()
                        .setConnectionRequestTimeout(timeout).setResponseTimeout(timeout).build())
                .disableRedirectHandling()
                .disableAutomaticRetries()
                .disableCookieManagement()
                .setUserAgent("MorningDeck/1.0")
                .build();
    }

    /** Whether a client ID is the URL of a metadata document, rather than the ID of a registered app. */
    public static boolean isDocumentUrl(String clientId) {
        return clientId != null && clientId.startsWith("https://");
    }

    public ClientMetadata fetch(String clientId) {
        validateUrl(clientId);
        ClientMetadata metadata = download(clientId);
        if (!clientId.equals(metadata.clientId())) {
            throw invalid("The client_id in the document is not its URL");
        }
        if (metadata.tokenEndpointAuthMethod() != null && !"none".equals(metadata.tokenEndpointAuthMethod())) {
            throw invalid("Only the token_endpoint_auth_method none is supported");
        }
        metadata.validateRedirectUris();
        return metadata;
    }

    ClientMetadata download(String url) {
        try {
            byte[] body = httpClient.execute(new HttpGet(url), ClientMetadataDocumentFetcher::readBody);
            ClientMetadata metadata = objectMapper.readValue(body, ClientMetadata.class);
            if (metadata == null) {
                throw invalid("The document is empty");
            }
            return metadata;
        } catch (IOException e) {
            throw invalid("The document cannot be read: " + e.getMessage());
        }
    }

    static void validateUrl(String clientId) {
        URI uri;
        try {
            uri = URI.create(clientId);
        } catch (IllegalArgumentException e) {
            throw invalid("Not a valid URL");
        }
        String path = uri.getRawPath();
        if (clientId.length() > MAX_URL_LENGTH || !"https".equals(uri.getScheme()) || uri.getHost() == null
                || uri.getPort() != -1 || uri.getRawUserInfo() != null || uri.getRawQuery() != null
                || uri.getRawFragment() != null || path == null || path.length() < 2
                || !uri.normalize().getRawPath().equals(path)) {
            throw invalid("The URL must be https on the default port, with a path, and without query, fragment or credentials");
        }
    }

    private static byte[] readBody(ClassicHttpResponse response) throws IOException {
        if (response.getCode() != 200 || response.getEntity() == null) {
            throw new IOException("HTTP status " + response.getCode());
        }
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        try (InputStream content = response.getEntity().getContent()) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            byte[] buffer = new byte[2048];
            int read;
            while ((read = content.read(buffer)) != -1) {
                body.write(buffer, 0, read);
                if (body.size() > MAX_DOCUMENT_SIZE) {
                    throw new IOException("larger than " + MAX_DOCUMENT_SIZE + " bytes");
                }
                if (System.nanoTime() > deadline) {
                    throw new IOException("too slow");
                }
            }
            return body.toByteArray();
        }
    }

    private static InvalidClientMetadataException invalid(String message) {
        return new InvalidClientMetadataException("invalid_client_metadata", message);
    }

    static boolean isPublic(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return false;
        }
        byte[] bytes = address.getAddress();
        int first = bytes[0] & 0xff;
        int second = bytes[1] & 0xff;
        if (address instanceof Inet4Address) {
            boolean carrierNat = first == 100 && second >= 64 && second < 128;
            boolean benchmark = first == 198 && (second == 18 || second == 19);
            boolean ietfProtocols = first == 192 && second == 0 && bytes[2] == 0;
            return first != 0 && first < 240 && !carrierNat && !benchmark && !ietfProtocols;
        }
        // Global unicast addresses, without those that embed an IPv4 address (Teredo and 6to4)
        boolean teredo = first == 0x20 && second == 0x01 && bytes[2] == 0 && bytes[3] == 0;
        boolean sixToFour = first == 0x20 && second == 0x02;
        return (first & 0xe0) == 0x20 && !teredo && !sixToFour;
    }

    private static class PublicAddressResolver extends SystemDefaultDnsResolver {
        @Override
        public InetAddress[] resolve(String host) throws UnknownHostException {
            InetAddress[] addresses = super.resolve(host);
            for (InetAddress address : addresses) {
                if (!isPublic(address)) {
                    throw new UnknownHostException(host + " is not a public address");
                }
            }
            return addresses;
        }
    }
}
