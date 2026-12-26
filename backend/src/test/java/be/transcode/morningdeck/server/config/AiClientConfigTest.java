package be.transcode.morningdeck.server.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;

class AiClientConfigTest {

    @ParameterizedTest(name = "{0} -> {1}")
    @DisplayName("Should accept documented provider URLs with or without /v1")
    @CsvSource({
            "https://api.openai.com, https://api.openai.com/v1",
            "https://api.openai.com/, https://api.openai.com/v1",
            "https://api.openai.com/v1, https://api.openai.com/v1",
            "https://openrouter.ai/api/v1, https://openrouter.ai/api/v1",
            "http://host.docker.internal:11434/v1/, http://host.docker.internal:11434/v1",
            "https://api.groq.com/openai, https://api.groq.com/openai/v1"
    })
    void shouldNormaliseBaseUrl(String configured, String expected) {
        assertThat(AiClientConfig.withVersionPath(configured)).isEqualTo(expected);
    }
}
