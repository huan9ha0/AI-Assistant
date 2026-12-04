package com.inventory.ai.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.boot.jackson.JsonComponent;

import java.io.IOException;

/**
 * 为 Spring AI 1.1.8 的 DeepSeek 请求补充关闭思考模式参数。
 *
 * <p>当前版本尚未暴露 thinking 配置，统一序列化为
 * {@code "thinking":{"type":"disabled"}}，同时保留原请求全部字段。</p>
 */
@JsonComponent
public class DeepSeekThinkingDisabledSerializer
        extends JsonSerializer<DeepSeekApi.ChatCompletionRequest> {

    /** 序列化 DeepSeek 对话请求并显式关闭思考模式。 */
    @Override
    public void serialize(
            DeepSeekApi.ChatCompletionRequest request,
            JsonGenerator generator,
            SerializerProvider serializers
    ) throws IOException {
        generator.writeStartObject();
        writeField(generator, "messages", request.messages());
        writeField(generator, "model", request.model());
        writeField(generator, "frequency_penalty", request.frequencyPenalty());
        writeField(generator, "max_tokens", request.maxTokens());
        writeField(generator, "presence_penalty", request.presencePenalty());
        writeField(generator, "response_format", request.responseFormat());
        writeField(generator, "stop", request.stop());
        writeField(generator, "stream", request.stream());
        writeField(generator, "temperature", request.temperature());
        writeField(generator, "top_p", request.topP());
        writeField(generator, "logprobs", request.logprobs());
        writeField(generator, "top_logprobs", request.topLogprobs());
        writeField(generator, "tools", request.tools());
        writeField(generator, "tool_choice", request.toolChoice());
        generator.writeObjectFieldStart("thinking");
        generator.writeStringField("type", "disabled");
        generator.writeEndObject();
        generator.writeEndObject();
    }

    /** 保持 Spring AI 原有的空字段不输出行为。 */
    private void writeField(JsonGenerator generator, String name, Object value) throws IOException {
        if (value != null) {
            generator.writeObjectField(name, value);
        }
    }
}
