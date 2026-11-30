package com.inventory.ai.memory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * 会话记忆窗口裁剪逻辑测试。
 *
 * <p>裁剪判据是 token 预算，测试里把预算调小以便用少量消息触发。</p>
 */
@ExtendWith(MockitoExtension.class)
class SummarizingChatMemoryTest {

    private static final String MEMORY_KEY = "ai:memory:7:100:conv-1";

    /** 单条测试消息约 45 字符，按 2.5 字符/token 估算约 18 token。 */
    private static final int TOKENS_PER_MESSAGE = 18;

    @Mock
    private ChatMemoryRepository chatMemoryRepository;

    @Mock
    private ChatMemorySummaryRepository summaryRepository;

    @Mock
    private AiConversationSummarizer summarizer;

    private final AiMemoryProperties properties = new AiMemoryProperties();
    private SummarizingChatMemory memory;

    @BeforeEach
    void setUp() {
        properties.setMaxTokens(TOKENS_PER_MESSAGE * 5);
        properties.setKeepRecentTokens(TOKENS_PER_MESSAGE * 2);
        memory = new SummarizingChatMemory(
                chatMemoryRepository,
                summaryRepository,
                summarizer,
                properties
        );
    }

    @Test
    void shouldNotSummarizeWhenWithinTokenBudget() {
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(List.of(new UserMessage("旧消息")));

        memory.add(MEMORY_KEY, List.of(new UserMessage("新消息")));

        verifyNoInteractions(summarizer);
        verify(chatMemoryRepository).saveAll(eq(MEMORY_KEY), anyList());
    }

    @Test
    void shouldSummarizeWhenExceedingTokenBudget() {
        // 5 条历史 + 1 条新消息 = 6 条，超出 5 条的预算
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(history(5));
        when(summarizer.summarize(eq(MEMORY_KEY), isNull(), anyList()))
                .thenReturn("结构化摘要");

        memory.add(MEMORY_KEY, List.of(new UserMessage("新消息")));

        ArgumentCaptor<List<Message>> summaryInput = captor();
        verify(summarizer).summarize(eq(MEMORY_KEY), isNull(), summaryInput.capture());
        // 只压缩保留段之前的部分，不把整个窗口都送去压缩
        assertEquals(3, summaryInput.getValue().size());

        ArgumentCaptor<List<Message>> saved = captor();
        verify(chatMemoryRepository).saveAll(eq(MEMORY_KEY), saved.capture());
        // 保留最近 2 条量级的原文 + 新消息
        assertEquals(3, saved.getValue().size());
        assertEquals("新消息", saved.getValue().get(saved.getValue().size() - 1).getText());
        verify(summaryRepository).saveSummary(eq(MEMORY_KEY), contains("结构化摘要"));
    }

    @Test
    void shouldPassExistingSummaryForIterativeCompaction() {
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(history(5));
        when(summaryRepository.findSummary(MEMORY_KEY)).thenReturn("已有摘要");
        when(summarizer.summarize(eq(MEMORY_KEY), eq("已有摘要"), anyList()))
                .thenReturn("更新后的摘要");

        memory.add(MEMORY_KEY, List.of(new UserMessage("新消息")));

        // 已有摘要走迭代模板，由摘要器拼进 previous-summary 段，而不是混进消息列表
        verify(summarizer).summarize(eq(MEMORY_KEY), eq("已有摘要"), anyList());
        verify(summaryRepository).saveSummary(eq(MEMORY_KEY), eq("更新后的摘要"));
    }

    @Test
    void shouldKeepFullWindowWhenSummaryBlank() {
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(history(5));
        when(summarizer.summarize(eq(MEMORY_KEY), isNull(), anyList()))
                .thenReturn("   ");

        memory.add(MEMORY_KEY, List.of(new UserMessage("新消息")));

        // 摘要失败不丢消息：保留完整窗口等待下轮重试
        ArgumentCaptor<List<Message>> saved = captor();
        verify(chatMemoryRepository).saveAll(eq(MEMORY_KEY), saved.capture());
        assertEquals(6, saved.getValue().size());
        verify(summaryRepository, never()).saveSummary(any(), any());
    }

    @Test
    void shouldNotCompressWhenKeepBudgetConsumesAllMessages() {
        properties.setKeepRecentTokens(TOKENS_PER_MESSAGE * 100);
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(history(5));

        memory.add(MEMORY_KEY, List.of(new UserMessage("新消息")));

        // 保留段覆盖全部消息时没有可压缩内容，只保存不摘要
        verifyNoInteractions(summarizer);
        ArgumentCaptor<List<Message>> saved = captor();
        verify(chatMemoryRepository).saveAll(eq(MEMORY_KEY), saved.capture());
        assertEquals(6, saved.getValue().size());
    }

    @Test
    void shouldReturnWindowOnlyWhenNoSummary() {
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(List.of(new UserMessage("你好")));
        when(summaryRepository.findSummary(MEMORY_KEY)).thenReturn(null);

        List<Message> result = memory.get(MEMORY_KEY);

        assertEquals(1, result.size());
        assertEquals(MessageType.USER, result.get(0).getMessageType());
    }

    @Test
    void shouldPrependSummaryAsSystemMessage() {
        when(chatMemoryRepository.findByConversationId(MEMORY_KEY))
                .thenReturn(List.of(new UserMessage("你好")));
        when(summaryRepository.findSummary(MEMORY_KEY)).thenReturn("早期摘要");

        List<Message> result = memory.get(MEMORY_KEY);

        assertEquals(2, result.size());
        assertEquals(MessageType.SYSTEM, result.get(0).getMessageType());
        assertEquals("你好", result.get(1).getText());
    }

    @Test
    void shouldClearMessagesAndSummaryTogether() {
        memory.clear(MEMORY_KEY);

        verify(chatMemoryRepository).deleteByConversationId(MEMORY_KEY);
    }

    /** 构造指定条数的历史消息，每条长度固定，便于估算 token。 */
    private static List<Message> history(int count) {
        List<Message> messages = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            messages.add(new UserMessage("旧消息" + i + "：" + "填充内容".repeat(10)));
        }
        return messages;
    }

    @SuppressWarnings("unchecked")
    private static ArgumentCaptor<List<Message>> captor() {
        return ArgumentCaptor.forClass(List.class);
    }
}
