package be.transcode.morningdeck.server.mcp;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class McpPropertiesTest {

    @Test
    void shouldDeriveResourceUrl() {
        assertThat(new McpProperties(true, "https://api.example.com/").resourceUrl()).isEqualTo("https://api.example.com/mcp");
        assertThat(new McpProperties(true, "http://localhost:8080").resourceUrl()).isEqualTo("http://localhost:8080/mcp");
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "api.example.com", "ftp://example.com", "https://example.com/api", "https://example.com?a=b"})
    void shouldRefuseUnusableAddress(String baseUrl) {
        assertThatThrownBy(() -> new McpProperties(true, baseUrl)).isInstanceOf(IllegalArgumentException.class);
        assertThat(new McpProperties(false, baseUrl).enabled()).as("Not checked when disabled").isFalse();
    }
}
