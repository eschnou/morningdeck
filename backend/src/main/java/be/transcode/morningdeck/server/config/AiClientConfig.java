package be.transcode.morningdeck.server.config;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.model.openai.autoconfigure.OpenAiCommonProperties;
import org.springframework.ai.model.openai.autoconfigure.OpenAiConnectionDetails;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configuration for the AI ChatClient. The model is chosen per request, see SpringAiService.
 */
@Configuration
@ConditionalOnProperty(prefix = "application.ai", name = "provider", havingValue = "openai")
public class AiClientConfig {

    /**
     * Accepts provider URLs with or without the version path. Spring AI 1.x appended {@code /v1} itself,
     * Spring AI 2.x expects it in the base URL, and existing installations have both forms configured.
     */
    @Bean
    public OpenAiConnectionDetails openAiConnectionDetails(OpenAiCommonProperties properties) {
        String baseUrl = withVersionPath(properties.getBaseUrl());
        String apiKey = properties.getApiKey();
        return new OpenAiConnectionDetails() {
            @Override
            public String getBaseUrl() {
                return baseUrl;
            }

            @Override
            public String getApiKey() {
                return apiKey;
            }
        };
    }

    static String withVersionPath(String baseUrl) {
        if (baseUrl == null || baseUrl.isBlank()) {
            return baseUrl;
        }
        String trimmed = baseUrl.strip().replaceAll("/+$", "");
        return trimmed.endsWith("/v1") ? trimmed : trimmed + "/v1";
    }

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder) {
        return builder.build();
    }
}
