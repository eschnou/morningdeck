package be.transcode.morningdeck.server.provider.ai;

import be.transcode.morningdeck.server.config.AiClientConfig;
import be.transcode.morningdeck.server.provider.ai.model.ScoreResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.tomakehurst.wiremock.junit5.WireMockRuntimeInfo;
import com.github.tomakehurst.wiremock.junit5.WireMockTest;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.ai.model.chat.client.autoconfigure.ChatClientAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static com.github.tomakehurst.wiremock.client.WireMock.*;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks the request that reaches the LLM provider, through the real Spring AI stack.
 */
@WireMockTest
class SpringAiServiceTest {

    @Test
    @DisplayName("Should send the configured model, temperature and response schema to the versioned endpoint")
    void shouldSendCompleteOptions(WireMockRuntimeInfo wireMock) {
        stubFor(post("/v1/chat/completions").willReturn(okJson("""
                {"id": "x", "object": "chat.completion", "created": 1, "model": "lite-model",
                 "choices": [{"index": 0, "finish_reason": "stop", "message":
                    {"role": "assistant", "content": "{\\"score\\": 42, \\"reasoning\\": \\"because\\"}"}}],
                 "usage": {"prompt_tokens": 1, "completion_tokens": 1, "total_tokens": 2}}
                """)));

        new ApplicationContextRunner()
                .withConfiguration(AutoConfigurations.of(
                        OpenAiChatAutoConfiguration.class,
                        ChatClientAutoConfiguration.class,
                        ToolCallingAutoConfiguration.class))
                .withUserConfiguration(AiClientConfig.class, SpringAiService.class)
                .withBean(ObjectMapper.class)
                .withPropertyValues(
                        "application.ai.provider=openai",
                        "application.ai.models.lite=lite-model",
                        "application.ai.models.heavy=heavy-model",
                        "application.ai.temperature=0.7",
                        "spring.ai.openai.api-key=test-key",
                        "spring.ai.openai.base-url=" + wireMock.getHttpBaseUrl(),
                        "spring.ai.openai.chat.model=fallback-model")
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    ScoreResult result = context.getBean(SpringAiService.class).score("title", "summary", "criteria");
                    assertThat(result.score()).isEqualTo(42);
                });

        verify(postRequestedFor(urlEqualTo("/v1/chat/completions"))
                .withHeader("Authorization", equalTo("Bearer test-key"))
                .withRequestBody(matchingJsonPath("$.model", equalTo("lite-model")))
                .withRequestBody(matchingJsonPath("$.temperature", equalTo("0.7")))
                .withRequestBody(matchingJsonPath("$.response_format.type", equalTo("json_schema")))
                .withRequestBody(matchingJsonPath("$.response_format.json_schema.strict", equalTo("true"))));
    }
}
