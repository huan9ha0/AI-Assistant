package com.inventory.ai.agent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import org.junit.jupiter.api.Test;
import org.mockito.Answers;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.tool.ToolCallbackProvider;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AgentDecisionServiceTest {

    @Test
    void shouldMapNativeSingleToolAndKeepProviderId() {
        ChatClient client = clientReturning(response("TOOL_CALLS",
                AssistantMessage.builder().content("").toolCalls(List.of(
                        new AssistantMessage.ToolCall("call-1", "function", "query_inventory", "{\"skuCode\":\"A\"}"))).build()));
        AgentWorkingMemory memory = memory();
        AgentDecision decision = service().decide(client, memory, ToolCallbackProvider.from(),
                "run", "main", 1, 3, true);

        assertEquals(AgentAction.CALL_TOOL, decision.action());
        assertEquals("call-1", decision.toolCallId());
        assertFalse(memory.nativeMessages().isEmpty());
    }

    @Test
    void shouldKeepCompleteToolFrameWhenTrailingEmptyFrameExists() {
        ChatClient client = clientReturningStream(
                response("TOOL_CALLS", AssistantMessage.builder().toolCalls(List.of(
                        new AssistantMessage.ToolCall("call-1", "function", "query_inventory", "{}"))).build()),
                mock(ChatResponse.class, Answers.RETURNS_DEEP_STUBS));
        AgentWorkingMemory memory = memory();
        AgentDecision decision = service().decideStreaming(client, memory, ToolCallbackProvider.from(),
                "run", "main", 1, 3, true, ignored -> fail("工具调用不能泄漏到 SSE"));

        assertEquals(AgentAction.CALL_TOOL, decision.action());
        assertEquals("call-1", decision.toolCallId());
    }

    @Test
    void shouldForwardOnlyValidatedStopText() {
        ChatClient client = clientReturningStream(response("STOP", new AssistantMessage("最终回答")));
        StringBuilder received = new StringBuilder();

        AgentDecision decision = service().decideStreaming(client, memory(), ToolCallbackProvider.from(),
                "run", "main", 1, 3, true, received::append);

        assertEquals(AgentAction.FINISH, decision.action());
        assertEquals("最终回答", received.toString());
    }

    @Test
    void shouldRejectTruncatedOrEmptyResponses() {
        assertThrows(IllegalArgumentException.class, () -> service().decide(
                clientReturning(response("LENGTH", new AssistantMessage("不完整"))), memory(),
                ToolCallbackProvider.from(), "run", "main", 1, 3, true));
        assertThrows(RuntimeException.class, () -> service().decide(
                clientReturning(null), memory(), ToolCallbackProvider.from(), "run", "main", 1, 3, true));
    }

    @Test
    void shouldNotLeakTextBeforeNativeToolFrame() {
        ChatClient client = clientReturningStream(
                response(null, new AssistantMessage("正在查询")),
                response("TOOL_CALLS", AssistantMessage.builder().toolCalls(List.of(
                        new AssistantMessage.ToolCall("call-1", "function", "query_inventory", "{}"))).build()));
        StringBuilder sent = new StringBuilder();

        AgentDecision decision = service().decideStreaming(client, memory(), ToolCallbackProvider.from(),
                "run", "main", 1, 3, true, sent::append);

        assertEquals(AgentAction.CALL_TOOL, decision.action());
        assertTrue(sent.isEmpty());
    }

    @Test
    void shouldPropagateStreamFailureWithoutOutput() {
        ChatClient client = clientReturningStreamFlux(Flux.error(new IllegalStateException("SSE 中断")));
        StringBuilder sent = new StringBuilder();

        assertThrows(IllegalStateException.class, () -> service().decideStreaming(client, memory(),
                ToolCallbackProvider.from(), "run", "main", 1, 3, true, sent::append));
        assertTrue(sent.isEmpty());
    }

    @Test
    void shouldRejectMissingFinishEmptyStopAndInvalidToolIds() {
        assertThrows(IllegalArgumentException.class, () -> service().decide(clientReturning(response(null,
                new AssistantMessage("未结束"))), memory(), ToolCallbackProvider.from(), "run", "main", 1, 3, true));
        assertThrows(IllegalArgumentException.class, () -> service().decide(clientReturning(response("STOP",
                new AssistantMessage(""))), memory(), ToolCallbackProvider.from(), "run", "main", 1, 3, true));
        assertThrows(IllegalArgumentException.class, () -> service().decide(clientReturning(response("TOOL_CALLS",
                AssistantMessage.builder().toolCalls(List.of(new AssistantMessage.ToolCall("", "function", "x", "{}"))).build())),
                memory(), ToolCallbackProvider.from(), "run", "main", 1, 3, true));
        assertThrows(IllegalArgumentException.class, () -> service().decide(clientReturning(response("TOOL_CALLS",
                AssistantMessage.builder().toolCalls(List.of(
                        new AssistantMessage.ToolCall("same", "function", "a", "{}"),
                        new AssistantMessage.ToolCall("same", "function", "b", "{}"))).build())),
                memory(), ToolCallbackProvider.from(), "run", "main", 1, 3, true));
    }

    @Test
    void shouldKeepUsageFromTrailingEmptyChoicesFrameInTrace() {
        Usage usage = mock(Usage.class);
        when(usage.getPromptTokens()).thenReturn(7);
        when(usage.getCompletionTokens()).thenReturn(3);
        when(usage.getTotalTokens()).thenReturn(10);
        ChatResponse usageOnly = mock(ChatResponse.class, Answers.RETURNS_DEEP_STUBS);
        when(usageOnly.getResults()).thenReturn(List.of());
        when(usageOnly.getMetadata().getUsage()).thenReturn(usage);
        ChatClient client = clientReturningStream(response("TOOL_CALLS", AssistantMessage.builder().toolCalls(List.of(
                new AssistantMessage.ToolCall("call-1", "function", "query_inventory", "{}"))).build()), usageOnly);

        try (AiDiagnosticTrace.Session session = AiDiagnosticTrace.open("usage")) {
            service().decideStreaming(client, memory(), ToolCallbackProvider.from(),
                    "run", "main", 1, 3, true, ignored -> { });
            Object tracedUsage = session.snapshot().events().stream()
                    .filter(event -> "agent.decision.result".equals(event.type()))
                    .findFirst().orElseThrow().fields().get("usage");
            // 输入/输出 token 字段按既有 trace 规则脱敏，总量用于确认尾帧 usage 没有丢失。
            assertEquals(10, ((java.util.Map<?, ?>) tracedUsage).get("totalTokens"));
        }
    }

    private AgentDecisionService service() {
        ExternalDependencyIsolationExecutor isolation = mock(ExternalDependencyIsolationExecutor.class);
        when(isolation.executeAiProvider(any(Supplier.class))).thenAnswer(invocation ->
                ((Supplier<?>) invocation.getArgument(0)).get());
        when(isolation.executeAiProvider(org.mockito.ArgumentMatchers.<Flux<ChatResponse>>any()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        return new AgentDecisionService(new ObjectMapper(), isolation, new AgentLoopProperties());
    }

    private AgentWorkingMemory memory() {
        return new AgentWorkingMemory("查询库存", null, new AgentLoopProperties());
    }

    private ChatClient clientReturning(ChatResponse response) {
        ChatClient client = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = mock(ChatClient.ChatClientRequestSpec.class);
        ChatClient.CallResponseSpec call = mock(ChatClient.CallResponseSpec.class);
        when(client.prompt()).thenReturn(request);
        when(request.messages(anyList())).thenReturn(request);
        when(request.messages(org.mockito.ArgumentMatchers.<Message[]>any())).thenReturn(request);
        when(request.options(any())).thenReturn(request);
        when(request.call()).thenReturn(call);
        when(call.chatResponse()).thenReturn(response);
        return client;
    }

    private ChatClient clientReturningStream(ChatResponse... responses) {
        return clientReturningStreamFlux(Flux.fromArray(responses));
    }

    private ChatClient clientReturningStreamFlux(Flux<ChatResponse> responses) {
        ChatClient client = clientReturning(null);
        ChatClient.ChatClientRequestSpec request = client.prompt();
        ChatClient.StreamResponseSpec stream = mock(ChatClient.StreamResponseSpec.class);
        when(request.stream()).thenReturn(stream);
        when(stream.chatResponse()).thenReturn(responses);
        return client;
    }

    private ChatResponse response(String finishReason, AssistantMessage assistant) {
        ChatResponse response = mock(ChatResponse.class, Answers.RETURNS_DEEP_STUBS);
        Generation generation = mock(Generation.class, Answers.RETURNS_DEEP_STUBS);
        when(response.getResults()).thenReturn(List.of(generation));
        when(response.getResult()).thenReturn(generation);
        when(generation.getOutput()).thenReturn(assistant);
        when(generation.getMetadata().getFinishReason()).thenReturn(finishReason);
        return response;
    }
}
