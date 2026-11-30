package com.inventory.ai.memory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Redis 会话记忆仓库测试。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RedisChatMemoryRepositoryTest {

    private static final String MEMORY_KEY = "ai:memory:7:100:conv-1";

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    private final AiMemoryProperties properties = new AiMemoryProperties();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private RedisChatMemoryRepository repository;

    @BeforeEach
    void setUp() {
        repository = new RedisChatMemoryRepository(
                stringRedisTemplate,
                objectMapper,
                properties
        );
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);
    }

    @Test
    void shouldSaveOnlyUserAndAssistantMessagesWithTtl() throws Exception {
        // Arrange：包含系统指令与问答消息
        List<Message> messages = List.of(
                new SystemMessage("你是进销存助手"),
                new UserMessage("当前库存多少？"),
                new AssistantMessage("A商品库存100件")
        );

        // Act：保存会话记忆
        repository.saveAll(MEMORY_KEY, messages);

        // Assert：系统指令被过滤，问答消息写入并设置过期时间
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                eq(MEMORY_KEY),
                jsonCaptor.capture(),
                eq(properties.getTtl())
        );
        List<MemoryMessageRecord> records = objectMapper.readValue(
                jsonCaptor.getValue(),
                new TypeReference<List<MemoryMessageRecord>>() {
                }
        );
        assertEquals(2, records.size());
        assertEquals("USER", records.get(0).getType());
        assertEquals("ASSISTANT", records.get(1).getType());
    }

    @Test
    void shouldTruncateToMaxMessages() throws Exception {
        // Arrange：超过窗口大小的消息列表
        List<Message> messages = new java.util.ArrayList<>();
        for (int i = 0; i < properties.getHardMaxMessages() + 3; i++) {
            messages.add(new UserMessage("第" + i + "条"));
        }

        // Act：保存会话记忆
        repository.saveAll(MEMORY_KEY, messages);

        // Assert：只保留最近 maxMessages 条
        ArgumentCaptor<String> jsonCaptor = ArgumentCaptor.forClass(String.class);
        verify(valueOperations).set(
                eq(MEMORY_KEY),
                jsonCaptor.capture(),
                eq(properties.getTtl())
        );
        List<MemoryMessageRecord> records = objectMapper.readValue(
                jsonCaptor.getValue(),
                new TypeReference<List<MemoryMessageRecord>>() {
                }
        );
        assertEquals(properties.getHardMaxMessages(), records.size());
        assertEquals("第3条", records.get(0).getText());
    }

    @Test
    void shouldFindMessagesFromRedis() throws Exception {
        // Arrange：Redis 中存在会话记录
        String json = objectMapper.writeValueAsString(List.of(
                new MemoryMessageRecord("USER", "你好"),
                new MemoryMessageRecord("ASSISTANT", "你好，有什么可以帮你")
        ));
        when(valueOperations.get(MEMORY_KEY)).thenReturn(json);

        // Act：读取会话记忆
        List<Message> messages = repository.findByConversationId(MEMORY_KEY);

        // Assert：正确还原为 USER/ASSISTANT 消息
        assertEquals(2, messages.size());
        assertEquals(MessageType.USER, messages.get(0).getMessageType());
        assertEquals("你好，有什么可以帮你", messages.get(1).getText());
    }

    @Test
    void shouldReturnEmptyWhenKeyMissing() {
        when(valueOperations.get(MEMORY_KEY)).thenReturn(null);

        assertTrue(repository.findByConversationId(MEMORY_KEY).isEmpty());
    }

    @Test
    void shouldFallbackToEmptyWhenJsonCorrupt() {
        when(valueOperations.get(MEMORY_KEY)).thenReturn("{broken");

        assertTrue(repository.findByConversationId(MEMORY_KEY).isEmpty());
    }

    @Test
    void shouldDeleteSummaryTogetherWithMessages() {
        repository.deleteByConversationId(MEMORY_KEY);

        verify(stringRedisTemplate).delete(MEMORY_KEY);
        verify(stringRedisTemplate).delete(MEMORY_KEY + ":summary");
    }

    @Test
    void shouldSaveAndFindSummary() {
        repository.saveSummary(MEMORY_KEY, "早期摘要");
        verify(valueOperations).set(
                MEMORY_KEY + ":summary",
                "早期摘要",
                properties.getTtl()
        );

        when(valueOperations.get(MEMORY_KEY + ":summary"))
                .thenReturn("早期摘要");
        assertEquals("早期摘要", repository.findSummary(MEMORY_KEY));
    }
}
