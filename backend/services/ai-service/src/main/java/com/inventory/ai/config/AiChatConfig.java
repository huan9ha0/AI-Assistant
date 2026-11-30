package com.inventory.ai.config;

import com.inventory.ai.query.AnalyticsQueryTool;
import com.inventory.ai.query.BusinessQueryTool;
import com.inventory.ai.query.QueryTemplateRegistry;
import com.inventory.ai.tool.KnowledgeSearchTool;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.ToolCallbackProvider;
import org.springframework.ai.tool.method.MethodToolCallbackProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * AI对话配置
 * 负责创建企业进销存业务助手使用的ChatClient
 */
@Configuration
public class AiChatConfig {

    /** 业务查询工具名前缀：query_<queryId>。 */
    private static final String QUERY_TOOL_PREFIX = "query_";

    private final KnowledgeSearchTool knowledgeSearchTool;
    private final BusinessQueryTool businessQueryTool;
    private final AnalyticsQueryTool analyticsQueryTool;
    private final QueryTemplateRegistry queryRegistry;

    public AiChatConfig(KnowledgeSearchTool knowledgeSearchTool,
                        BusinessQueryTool businessQueryTool,
                        AnalyticsQueryTool analyticsQueryTool,
                        QueryTemplateRegistry queryRegistry) {
        this.knowledgeSearchTool = knowledgeSearchTool;
        this.businessQueryTool = businessQueryTool;
        this.analyticsQueryTool = analyticsQueryTool;
        this.queryRegistry = queryRegistry;
    }

    @Bean
    public ToolCallbackProvider mainAgentTools() {
        // 业务查询：13 个 query_* 工具在一个 provider 里，注册时按当前角色的 YAML roles 过滤。
        // 模型看不到无权查询，也就不会出现「先调用再被拒」的无效往返。
        ToolCallbackProvider businessTools = toolProvider(businessQueryTool);

        // 非业务查询类工具仍按角色分配（与 YAML 无关）。
        ToolCallbackProvider adminExtras = toolProvider(analyticsQueryTool, knowledgeSearchTool);
        ToolCallbackProvider staffExtras = toolProvider(knowledgeSearchTool);
        ToolCallbackProvider customerExtras = toolProvider(knowledgeSearchTool);
        ToolCallbackProvider noTools = ToolCallbackProvider.from();

        // 每次请求都从可信 UserContext 选择工具。
        return () -> {
            Long roleId = UserContext.getRoleId();
            Set<String> allowedQueries = queryRegistry.allowedQueryIds(roleId);

            List<ToolCallback> callbacks = new ArrayList<>();
            for (ToolCallback callback : businessTools.getToolCallbacks()) {
                String queryId = queryIdOf(callback.getToolDefinition().name());
                if (queryId != null && allowedQueries.contains(queryId)) {
                    callbacks.add(callback);
                }
            }
            callbacks.addAll(List.of(extrasFor(roleId, adminExtras, staffExtras,
                    customerExtras, noTools).getToolCallbacks()));
            return callbacks.toArray(ToolCallback[]::new);
        };
    }

    /** 非业务查询类工具按角色分配。 */
    private ToolCallbackProvider extrasFor(Long roleId,
                                           ToolCallbackProvider adminExtras,
                                           ToolCallbackProvider staffExtras,
                                           ToolCallbackProvider customerExtras,
                                           ToolCallbackProvider noTools) {
        if (Objects.equals(roleId, RoleConstants.SYSTEM_ADMIN)) {
            return adminExtras;
        }
        if (Objects.equals(roleId, RoleConstants.PURCHASE_ADMIN)
                || Objects.equals(roleId, RoleConstants.SALES)) {
            return staffExtras;
        }
        if (Objects.equals(roleId, RoleConstants.MERCHANT_USER)) {
            return customerExtras;
        }
        return noTools;
    }

    /** query_low_stock_alerts → low_stock_alerts；非查询工具返回 null。 */
    private static String queryIdOf(String toolName) {
        return toolName != null && toolName.startsWith(QUERY_TOOL_PREFIX)
                ? toolName.substring(QUERY_TOOL_PREFIX.length())
                : null;
    }

    /** 将当前角色允许的工具对象转换为 Spring AI 回调。 */
    private ToolCallbackProvider toolProvider(Object... tools) {
        return MethodToolCallbackProvider.builder().toolObjects(tools).build();
    }

    /** 主 Agent 使用原生工具调用；实际执行与结果回传由 Java 循环控制。 */
    @Bean
    public ChatClient mainAgentDecisionClient(
            @Qualifier("deepSeekChatModel") ChatModel chatModel
    ) {
        ClassPathResource resource = new ClassPathResource(
                "prompts/inventory-assistant-system.st"
        );

        return ChatClient.builder(chatModel)
                .defaultSystem(resource)
                .build();
    }

    /**
     * 摘要生成专用 ChatClient：不注册业务工具，只做文本压缩。
     */
    @Bean
    public ChatClient aiSummaryChatClient(
            @Qualifier("deepSeekChatModel") ChatModel chatModel
    ) {
        return ChatClient.builder(chatModel)
                .defaultSystem(
                        new ClassPathResource(
                                "prompts/ai-summary-system.st"
                        )
                )
                .build();
    }

    /** SSE请求线程只负责建立连接，实际Agent任务由有界线程池执行。 */
    @Bean("aiChatTaskExecutor")
    public TaskExecutor aiChatTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(16);
        executor.setQueueCapacity(50);
        executor.setThreadNamePrefix("ai-chat-");
        executor.initialize();
        return executor;
    }

    /** 批量只读工具的独立有界线程池，拒绝时由主线程记录失败，不挤占会话执行线程。 */
    @Bean("agentBatchToolExecutor")
    public TaskExecutor agentBatchToolExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(4);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(16);
        executor.setThreadNamePrefix("agent-batch-tool-");
        executor.setTaskDecorator(new ContextPropagatingTaskDecorator());
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        return executor;
    }

    /** 单线程发送轻量心跳，避免长时间模型调用期间连接被认为空闲。 */
    @Bean(name = "aiChatHeartbeatScheduler", destroyMethod = "shutdown")
    public ScheduledExecutorService aiChatHeartbeatScheduler() {
        return Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "ai-chat-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
    }

}
