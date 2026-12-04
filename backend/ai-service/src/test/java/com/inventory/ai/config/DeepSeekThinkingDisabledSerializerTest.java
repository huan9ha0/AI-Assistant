package com.inventory.ai.config;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.json.JsonTest;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@JsonTest
class DeepSeekThinkingDisabledSerializerTest {

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void shouldDisableThinkingAndKeepOriginalRequestFields() throws Exception {
        DeepSeekApi.ChatCompletionRequest request = new DeepSeekApi.ChatCompletionRequest(
                List.of(new DeepSeekApi.ChatCompletionMessage(
                        "查询库存",
                        DeepSeekApi.ChatCompletionMessage.Role.USER
                )),
                "deepseek-v4-flash",
                0.2,
                true
        );

        JsonNode root = objectMapper.readTree(objectMapper.writeValueAsString(request));

        assertThat(root.path("thinking").path("type").asText()).isEqualTo("disabled");
        assertThat(root.path("model").asText()).isEqualTo("deepseek-v4-flash");
        assertThat(root.path("temperature").asDouble()).isEqualTo(0.2);
        assertThat(root.path("stream").asBoolean()).isTrue();
        assertThat(root.path("messages").get(0).path("content").asText()).isEqualTo("查询库存");
        assertThat(root.has("presence_penalty")).isFalse();
    }
}
