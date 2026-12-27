package be.transcode.morningdeck.server.mcp.oauth;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import org.apache.hc.client5.http.SystemDefaultDnsResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.net.InetAddress;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.okJson;
import static com.github.tomakehurst.wiremock.client.WireMock.temporaryRedirect;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientMetadataDocumentFetcherTest {

    private final WireMockServer site = new WireMockServer(WireMockConfiguration.options().dynamicPort());

    @BeforeEach
    void start() {
        site.start();
    }

    @AfterEach
    void stop() {
        site.stop();
    }

    @Test
    void shouldReadDocument() {
        site.stubFor(get(anyUrl()).willReturn(okJson("""
                {"client_id": "https://agent.example.com/client.json", "client_name": "Agent", "jwks": {},
                 "redirect_uris": ["https://agent.example.com/callback"], "token_endpoint_auth_method": "none"}
                """)));
        ClientMetadata metadata = localFetcher().download(site.baseUrl() + "/client.json");
        assertThat(metadata.clientId()).isEqualTo("https://agent.example.com/client.json");
        assertThat(metadata.redirectUris()).containsExactly("https://agent.example.com/callback");
    }

    @Test
    void shouldNotConnectToInternalAddress() {
        site.stubFor(get(anyUrl()).willReturn(okJson("{}")));
        ClientMetadataDocumentFetcher fetcher = new ClientMetadataDocumentFetcher(new ObjectMapper());

        assertThatThrownBy(() -> fetcher.download(site.baseUrl() + "/client.json")).hasMessageContaining("not a public address");
        assertThatThrownBy(() -> fetcher.download("http://127.0.0.1:" + site.port() + "/client.json"))
                .isInstanceOf(InvalidClientMetadataException.class);
        assertThatThrownBy(() -> fetcher.download("http://[::1]:" + site.port() + "/client.json"))
                .isInstanceOf(InvalidClientMetadataException.class);
        assertThat(site.getAllServeEvents()).isEmpty();
    }

    @Test
    void shouldNotFollowRedirects() {
        site.stubFor(get(urlEqualTo("/client.json")).willReturn(temporaryRedirect("/internal")));
        site.stubFor(get(urlEqualTo("/internal")).willReturn(okJson("{}")));
        assertThatThrownBy(() -> localFetcher().download(site.baseUrl() + "/client.json")).hasMessageContaining("302");
        assertThat(site.getAllServeEvents()).hasSize(1);
    }

    @Test
    void shouldRefuseLargeOrInvalidDocument() {
        site.stubFor(get(urlEqualTo("/large")).willReturn(aResponse().withBody(" ".repeat(10_001))));
        site.stubFor(get(urlEqualTo("/html")).willReturn(aResponse().withBody("<html>")));
        assertThatThrownBy(() -> localFetcher().download(site.baseUrl() + "/large")).hasMessageContaining("larger than");
        assertThatThrownBy(() -> localFetcher().download(site.baseUrl() + "/html"))
                .isInstanceOf(InvalidClientMetadataException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"https://example.com", "https://example.com/", "http://example.com/client.json",
            "https://example.com:8443/client.json", "https://user@example.com/client.json", "https://example.com/client.json?a=b",
            "https://example.com/client.json#a", "https://example.com/a/../client.json", "https://exa mple.com/client.json"})
    void shouldRefuseUnusableUrl(String url) {
        assertThatThrownBy(() -> ClientMetadataDocumentFetcher.validateUrl(url)).isInstanceOf(InvalidClientMetadataException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0.0", "10.1.2.3", "100.64.0.1", "127.0.0.1", "169.254.169.254", "172.16.0.1", "192.168.1.1",
            "192.0.0.1", "198.18.0.1", "224.0.0.1", "255.255.255.255", "::", "::1", "fe80::1", "fc00::1", "fd00:ec2::254",
            "::ffff:10.0.0.1", "64:ff9b::a00:1", "2002:a00:1::", "2001::1"})
    void shouldRecognizeInternalAddresses(String address) throws Exception {
        assertThat(ClientMetadataDocumentFetcher.isPublic(InetAddress.getByName(address))).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"8.8.8.8", "100.128.0.1", "172.32.0.1", "192.0.2.1", "2606:4700::1111", "2001:4860:4860::8888"})
    void shouldRecognizePublicAddresses(String address) throws Exception {
        assertThat(ClientMetadataDocumentFetcher.isPublic(InetAddress.getByName(address))).isTrue();
    }

    private static ClientMetadataDocumentFetcher localFetcher() {
        return new ClientMetadataDocumentFetcher(new ObjectMapper(), new SystemDefaultDnsResolver());
    }
}
