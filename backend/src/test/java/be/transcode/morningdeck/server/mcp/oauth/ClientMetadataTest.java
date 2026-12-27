package be.transcode.morningdeck.server.mcp.oauth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientMetadataTest {

    @ParameterizedTest
    @ValueSource(strings = {"https://claude.ai/api/mcp/auth_callback", "http://localhost/callback", "http://127.0.0.1:33418",
            "http://[::1]:8000/callback", "cursor://anysphere.cursor-retrieval/oauth/callback", "com.example.app:/callback"})
    void shouldAcceptRedirectUrisOfApps(String uri) {
        assertThatCode(() -> withRedirectUris(List.of(uri)).validateRedirectUris()).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://example.com/callback", "http://localhost.example.com/", "https:///callback", "callback",
            "JavaScript:alert(1)", "data:text/html,x", "file:///etc/passwd", "https://user:pass@example.com/",
            "https://example.com/a,https://evil.com", "https://example.com/#a", "https://exa mple.com/"})
    void shouldRefuseOtherRedirectUris(String uri) {
        assertThatThrownBy(() -> withRedirectUris(List.of(uri)).validateRedirectUris())
                .isInstanceOf(InvalidClientMetadataException.class);
    }

    @Test
    void shouldLimitRedirectUris() {
        assertThatThrownBy(() -> withRedirectUris(null).validateRedirectUris()).isInstanceOf(InvalidClientMetadataException.class);
        assertThatThrownBy(() -> withRedirectUris(Collections.nCopies(11, "https://example.com/")).validateRedirectUris())
                .isInstanceOf(InvalidClientMetadataException.class);
    }

    @Test
    void shouldCleanName() {
        assertThat(new ClientMetadata(null, "  My\u202E \n agent\u200B ", null, null).displayName()).isEqualTo("My agent");
        assertThat(new ClientMetadata(null, "\n", null, null).displayName()).isEqualTo("Unnamed app");
        assertThat(new ClientMetadata(null, "x".repeat(500), null, null).displayName()).hasSize(81);
    }

    private static ClientMetadata withRedirectUris(List<String> uris) {
        return new ClientMetadata(null, "App", uris, null);
    }
}
