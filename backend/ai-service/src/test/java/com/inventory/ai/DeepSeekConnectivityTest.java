package com.inventory.ai;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * DeepSeek真实连通性测试
 * 仅在显式开启AI集成测试时调用外部模型，避免普通测试产生费用
 */
class DeepSeekConnectivityTest {

    /**
     * 验证DeepSeek API能够返回非空文本
     */
    @Test
    void shouldReturnNonBlankResponse() {
        String apiKey = System.getenv("DEEPSEEK_API_KEY");
        boolean integrationTestsEnabled = Boolean.parseBoolean(
                System.getenv("RUN_AI_INTEGRATION_TESTS")
        );

        assumeTrue(integrationTestsEnabled, "未开启AI集成测试");
        assumeTrue(apiKey != null && !apiKey.isBlank(), "未配置DeepSeek API Key");

        DeepSeekApi deepSeekApi = DeepSeekApi.builder()
                .apiKey(apiKey)
                .build();
        DeepSeekChatOptions options = DeepSeekChatOptions.builder()
                .model("deepseek-v4-flash")
                .temperature(0.0)
                .maxTokens(32)
                .build();
        DeepSeekChatModel chatModel = DeepSeekChatModel.builder()
                .deepSeekApi(deepSeekApi)
                .defaultOptions(options)
                .build();

        ChatResponse response = chatModel.call(new Prompt("请只回复：连接成功"));
        String content = response.getResult().getOutput().getText();

        assertNotNull(content);
        assertFalse(content.isBlank());
    }
}
