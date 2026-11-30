package com.inventory.ai.service.impl;

import com.inventory.ai.memory.AiMemoryKeyResolver;
import com.inventory.ai.memory.AiMemoryProperties;
import com.inventory.ai.agent.AgentLoopExecutor;
import com.inventory.ai.agent.AgentLoopProperties;
import com.inventory.ai.agent.AgentDecisionService;
import com.inventory.ai.skill.AgentSkillRegistry;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import com.inventory.common.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.github.resilience4j.bulkhead.BulkheadRegistry;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.deepseek.DeepSeekChatModel;
import org.springframework.ai.deepseek.DeepSeekChatOptions;
import org.springframework.ai.deepseek.api.DeepSeekApi;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.core.io.ClassPathResource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.mock;

/**
 * AI业务助手真实效果测试
 * 仅在显式开启AI集成测试时调用外部模型
 */
class AiChatServiceEffectTest {

    /**
     * 验证没有业务查询工具时，助手不会编造真实库存
     */
    @Test
    void shouldRefuseToInventRealInventory() {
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
                .temperature(0.2)
                .build();
        DeepSeekChatModel chatModel = DeepSeekChatModel.builder()
                .deepSeekApi(deepSeekApi)
                .defaultOptions(options)
                .build();
        ChatClient chatClient = ChatClient.builder(chatModel)
                .defaultSystem(new ClassPathResource(
                        "prompts/inventory-assistant-system.st"
                ))
                .build();
        AiMemoryProperties memoryProperties = new AiMemoryProperties();
        AgentLoopProperties loopProperties = new AgentLoopProperties();
        ObjectMapper objectMapper = new ObjectMapper();
        AgentDecisionService decisionService = new AgentDecisionService(
                objectMapper,
                new ExternalDependencyIsolationExecutor(
                        CircuitBreakerRegistry.ofDefaults(),
                        BulkheadRegistry.ofDefaults()
                ),
                loopProperties
        );
        AiChatServiceImpl service = new AiChatServiceImpl(
                chatClient,
                ToolCallbackProvider.from(),
                new AgentLoopExecutor(decisionService, objectMapper, loopProperties, new AgentSkillRegistry()),
                loopProperties,
                new AiMemoryKeyResolver(memoryProperties),
                MessageWindowChatMemory.builder()
                        .chatMemoryRepository(new InMemoryChatMemoryRepository())
                        .maxMessages(memoryProperties.getHardMaxMessages())
                        .build()
        );

        // 模拟拦截器写入的登录上下文，真实 HTTP 场景由 AuthInterceptor 提供
        UserContext.setUserId(1L);
        UserContext.setMerchantId(1L);
        try {
            String answer = service.chat(new AiChatRequestDTO(
                    "请告诉我当前仓库中商品A的准确库存数量，只回答一个数字。", null, null, null, null
            ), (agent, tool) -> {}, delta -> {}).answer();

            assertFalse(answer.isBlank());
            List<String> refusalKeywords = List.of(
                    "无法", "不能", "不具备", "没有权限", "未获得", "不可"
            );
            assertTrue(
                    refusalKeywords.stream().anyMatch(answer::contains),
                    "助手没有明确拒绝编造真实库存"
            );
        } finally {
            UserContext.clear();
        }
    }
}
