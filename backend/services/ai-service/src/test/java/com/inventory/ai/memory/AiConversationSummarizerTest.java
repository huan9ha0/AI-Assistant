package com.inventory.ai.memory;

import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Answers;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.UserMessage;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * 会话摘要生成器测试：正常生成、空结果降级、异常降级、长度截断、模板选择。
 */
@ExtendWith(MockitoExtension.class)
class AiConversationSummarizerTest {

    @Mock(answer = Answers.RETURNS_DEEP_STUBS)
    private ChatClient chatClient;

    @Mock
    private ExternalDependencyIsolationExecutor isolationExecutor;

    private final AiMemoryProperties properties = new AiMemoryProperties();
    private AiConversationSummarizer summarizer;

    @BeforeEach
    void setUp() {
        lenient().when(isolationExecutor.executeAiProvider(any(Supplier.class)))
                .thenAnswer(i -> ((Supplier<?>) i.getArgument(0)).get());
        summarizer = new AiConversationSummarizer(chatClient, properties, isolationExecutor);
    }

    @Test
    void shouldReturnSummaryWhenModelResponds() {
        when(chatClient.prompt().user(anyString()).call().content())
                .thenReturn("用户询问A商品库存，助手回答100件");

        String summary = summarizer.summarize(
                "ai:memory:1:1:conv-1",
                null,
                List.of(new UserMessage("A商品库存多少？"), new AssistantMessage("100件"))
        );

        assertEquals("用户询问A商品库存，助手回答100件", summary);
    }

    @Test
    void shouldReturnEmptyWhenModelResponseBlank() {
        when(chatClient.prompt().user(anyString()).call().content()).thenReturn("   ");

        assertTrue(summarizer.summarize("key", null, List.of(new UserMessage("你好"))).isEmpty());
    }

    @Test
    void shouldReturnEmptyWhenModelFails() {
        when(chatClient.prompt().user(anyString()).call().content())
                .thenThrow(new RuntimeException("模型异常"));

        assertTrue(summarizer.summarize("key", null, List.of(new UserMessage("你好"))).isEmpty());
    }

    @Test
    void shouldTruncateLongSummary() {
        String longSummary = "a".repeat(properties.getSummaryMaxCharacters() + 100);
        when(chatClient.prompt().user(anyString()).call().content()).thenReturn(longSummary);

        String summary = summarizer.summarize("key", null, List.of(new UserMessage("你好")));

        assertEquals(properties.getSummaryMaxCharacters(), summary.length());
    }

    @Test
    void shouldReturnEmptyForEmptyMessages() {
        assertTrue(summarizer.summarize("key", null, List.of()).isEmpty());
    }

    @Test
    void shouldUseInitialTemplateWhenNoPreviousSummary() {
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        when(chatClient.prompt().user(promptCaptor.capture()).call().content())
                .thenReturn("摘要");

        summarizer.summarize("key", null, List.of(new UserMessage("你好")));

        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("## 业务目标"), "首次压缩应使用结构化模板");
        assertFalse(prompt.contains("<previous-summary>"), "首次压缩不应出现迭代摘要段");
        assertTrue(prompt.contains("[用户]: 你好"), "消息应按说话方前缀序列化");
    }

    @Test
    void shouldUseUpdateTemplateWhenPreviousSummaryPresent() {
        ArgumentCaptor<String> promptCaptor = ArgumentCaptor.forClass(String.class);
        when(chatClient.prompt().user(promptCaptor.capture()).call().content())
                .thenReturn("摘要");

        summarizer.summarize("key", "已有摘要内容", List.of(new UserMessage("继续问")));

        String prompt = promptCaptor.getValue();
        assertTrue(prompt.contains("<previous-summary>"), "迭代压缩应隔离已有摘要");
        assertTrue(prompt.contains("已有摘要内容"), "已有摘要应原样带入模板");
        assertTrue(prompt.contains("[用户]: 继续问"), "新增消息应一并带入");
    }
}
