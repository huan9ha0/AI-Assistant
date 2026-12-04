package com.inventory.ai.memory;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Objects;

/**
 * Redis 会话记忆仓库。
 *
 * <p>调用方传入的 conversationId 即完整记忆 key（由 AiMemoryKeyResolver 拼接），
 * 仓库直接读写；只保留 USER/ASSISTANT 消息并截断到窗口大小，写入时刷新 TTL。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class RedisChatMemoryRepository
        implements ChatMemoryRepository, ChatMemorySummaryRepository {

    /** 摘要 key 后缀，与消息 key 同 TTL。 */
    private static final String SUMMARY_KEY_SUFFIX = ":summary";

    private final StringRedisTemplate stringRedisTemplate;
    private final ObjectMapper objectMapper;
    private final AiMemoryProperties properties;

    @Override
    public List<Message> findByConversationId(String conversationId) {
        String json = stringRedisTemplate.opsForValue().get(conversationId);
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<MemoryMessageRecord> records = objectMapper.readValue(
                    json,
                    new TypeReference<List<MemoryMessageRecord>>() {
                    }
            );
            return records.stream()
                    .map(this::toMessage)
                    .filter(Objects::nonNull)
                    .toList();
        } catch (JsonProcessingException e) {
            // 记忆读取失败降级为无记忆，不阻塞问答主流程
            log.warn("AI会话记忆反序列化失败，按无记忆处理，key={}", conversationId);
            return List.of();
        }
    }

    @Override
    public void saveAll(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        // 只保留用户与助手消息，过滤系统指令和工具中间结果，防止记忆污染
        List<MemoryMessageRecord> records = messages.stream()
                .filter(message -> message.getMessageType() == MessageType.USER
                        || message.getMessageType() == MessageType.ASSISTANT)
                .map(this::toRecord)
                .toList();
        // 条数硬上限：token 预算由 SummarizingChatMemory 控制，这里只防单个 key 膨胀
        int max = properties.getHardMaxMessages();
        if (records.size() > max) {
            records = records.subList(records.size() - max, records.size());
        }
        try {
            String json = objectMapper.writeValueAsString(records);
            stringRedisTemplate.opsForValue()
                    .set(conversationId, json, properties.getTtl());
        } catch (JsonProcessingException e) {
            // 序列化失败时仅记录告警，避免拖垮主流程
            log.warn("AI会话记忆序列化失败，key={}", conversationId, e);
        }
    }

    @Override
    public void deleteByConversationId(String conversationId) {
        stringRedisTemplate.delete(conversationId);
        // 会话删除联动删除摘要，避免残留
        stringRedisTemplate.delete(conversationId + SUMMARY_KEY_SUFFIX);
    }

    @Override
    public String findSummary(String conversationId) {
        return stringRedisTemplate.opsForValue()
                .get(conversationId + SUMMARY_KEY_SUFFIX);
    }

    @Override
    public void saveSummary(String conversationId, String summary) {
        stringRedisTemplate.opsForValue().set(
                conversationId + SUMMARY_KEY_SUFFIX,
                summary,
                properties.getTtl()
        );
    }

    @Override
    public List<String> findConversationIds() {
        // 当前调用链不需要列出全部会话；SCAN 实现成本高，暂返回空集合
        return List.of();
    }

    /**
     * 消息转轻量记录，只保留类型与文本。
     */
    private MemoryMessageRecord toRecord(Message message) {
        return new MemoryMessageRecord(
                message.getMessageType().name(),
                message.getText()
        );
    }

    /**
     * 轻量记录转消息；非法类型或空文本直接过滤。
     */
    private Message toMessage(MemoryMessageRecord record) {
        MessageType type;
        try {
            type = MessageType.valueOf(record.getType());
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (record.getText() == null || record.getText().isBlank()) {
            return null;
        }
        return switch (type) {
            case USER -> new UserMessage(record.getText());
            case ASSISTANT -> new AssistantMessage(record.getText());
            default -> null;
        };
    }
}
