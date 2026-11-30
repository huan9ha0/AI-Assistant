package com.inventory.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.ToolResponseMessage;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 把一轮任务里「发给模型的内容」和「模型返回的内容」逐条写成 JSONL，供人工回放。
 *
 * <p>只有设置环境变量 {@code AI_AGENT_TRANSCRIPT} 指向文件时才生效，默认完全关闭。
 * 写文件失败不影响执行：追踪是可选的观测手段，不能成为新的故障点。</p>
 */
final class AgentTranscript {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Object LOCK = new Object();
    private static final int TEXT_LIMIT = 4000;
    private static final String TARGET = System.getenv("AI_AGENT_TRANSCRIPT");

    private AgentTranscript() { }

    static boolean enabled() {
        return TARGET != null && !TARGET.isBlank();
    }

    static void record(String type, Object payload) {
        if (!enabled()) return;
        try {
            Map<String, Object> line = new LinkedHashMap<>();
            line.put("at", Instant.now().toString());
            line.put("type", type);
            line.put("payload", payload);
            String json = MAPPER.writeValueAsString(line);
            synchronized (LOCK) {
                Files.writeString(Path.of(TARGET), json + System.lineSeparator(),
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            }
        } catch (RuntimeException | java.io.IOException ignored) {
            // 追踪失败不能影响业务
        }
    }

    /** 把消息列表压成可读结构，保留角色、正文和工具调用/回包。 */
    static List<Map<String, Object>> describe(List<Message> messages) {
        List<Map<String, Object>> described = new ArrayList<>();
        if (messages == null) return described;
        for (Message message : messages) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("role", message.getMessageType().getValue());
            item.put("text", abbreviate(message.getText(), TEXT_LIMIT));
            if (message instanceof AssistantMessage assistant && !assistant.getToolCalls().isEmpty()) {
                item.put("toolCalls", assistant.getToolCalls().stream().map(call -> Map.of(
                        "id", nullSafe(call.id()),
                        "name", nullSafe(call.name()),
                        "arguments", abbreviate(call.arguments(), 1500))).toList());
            }
            if (message instanceof ToolResponseMessage responses) {
                item.put("toolResponses", responses.getResponses().stream().map(response -> Map.of(
                        "id", nullSafe(response.id()),
                        "name", nullSafe(response.name()),
                        "data", abbreviate(response.responseData(), 3000))).toList());
            }
            described.add(item);
        }
        return described;
    }

    static String abbreviate(String text, int limit) {
        if (text == null) return "";
        return text.length() <= limit ? text : text.substring(0, limit) + "…（共 " + text.length() + " 字，已截断）";
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }
}
