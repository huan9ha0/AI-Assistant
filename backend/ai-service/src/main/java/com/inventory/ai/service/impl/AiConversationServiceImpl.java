package com.inventory.ai.service.impl;

import com.inventory.ai.admission.AiAdmissionProperties;
import com.inventory.ai.admission.AiCapacityService;
import com.inventory.ai.service.AiChatService;
import com.inventory.ai.service.AiChatStream;
import com.inventory.ai.service.AiConversationService;
import com.inventory.ai.service.AiDiagnosticsService;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.UUID;
import java.util.Map;
import java.util.Objects;
import com.inventory.common.RoleConstants;
import java.util.concurrent.ScheduledExecutorService;

/**
 * AI 用户对话入口。
 *
 * <p>所有消息统一交给主 Agent。模型在一次对话中自行决定直接回答、检索知识库、
 * 调用业务查询工具或委派数据库调查 Agent。</p>
 */
@Service
@Slf4j
public class AiConversationServiceImpl implements AiConversationService {

    private final AiChatService aiChatService;
    private final AiCapacityService aiCapacityService;
    private final AiAdmissionProperties aiAdmissionProperties;
    private final TaskExecutor taskExecutor;
    private final ScheduledExecutorService heartbeatScheduler;
    private final AiDiagnosticsService diagnostics;

    public AiConversationServiceImpl(
            AiChatService aiChatService,
            AiCapacityService aiCapacityService,
            AiAdmissionProperties aiAdmissionProperties,
            @Qualifier("aiChatTaskExecutor") TaskExecutor taskExecutor,
            @Qualifier("aiChatHeartbeatScheduler") ScheduledExecutorService heartbeatScheduler,
            AiDiagnosticsService diagnostics
    ) {
        this.aiChatService = aiChatService;
        this.aiCapacityService = aiCapacityService;
        this.aiAdmissionProperties = aiAdmissionProperties;
        this.taskExecutor = taskExecutor;
        this.heartbeatScheduler = heartbeatScheduler;
        this.diagnostics = diagnostics;
    }

    /**
     * 申请统一 Agent 容量并完成一轮对话。
     *
     * @param userMessage 用户消息
     * @param conversationId 会话 ID
     * @return 主 Agent 最终回答
     */
    @Override
    public SseEmitter stream(AiChatRequestDTO request) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (!aiCapacityService.tryEnterUser(userId)) {
            throw tooManyRequests("上一个问题仍在处理中，请稍候");
        }
        int weight = aiAdmissionProperties.getAgentWeight();
        boolean needsModel = !"REJECT_EXECUTION".equals(request.action());
        boolean acquired = false;
        boolean handedOff = false;
        try {
            if (needsModel) {
                acquired = aiCapacityService.tryAcquire(weight);
                if (!acquired) {
                    throw tooManyRequests("当前 AI 请求较多，请稍后重试");
                }
            }
            Identity identity = new Identity(userId, UserContext.getRoleId(), UserContext.getMerchantId());
            String conversationId = request.conversationId() == null || request.conversationId().isBlank()
                    ? UUID.randomUUID().toString() : request.conversationId();
            AiChatRequestDTO normalized = new AiChatRequestDTO(
                    request.message(), conversationId, request.action(),
                    request.executionId(), request.executionRevision()
            );
            AiChatStream stream = new AiChatStream(heartbeatScheduler);
            boolean capacityAcquired = acquired;
            try {
                taskExecutor.execute(() -> executeStream(
                        normalized, stream, identity, weight, capacityAcquired));
            } catch (RuntimeException exception) {
                throw tooManyRequests("当前 AI 执行队列已满，请稍后重试");
            }
            handedOff = true;
            return stream.emitter();
        } catch (RuntimeException exception) {
            if (!handedOff) {
                if (acquired) {
                    aiCapacityService.release(weight);
                }
                aiCapacityService.leaveUser(userId);
            }
            throw exception;
        }
    }

    /** 在后台线程恢复可信登录上下文并执行完整Agent任务。 */
    private void executeStream(AiChatRequestDTO request, AiChatStream stream, Identity identity,
                               int weight, boolean acquired) {
        UserContext.setUserId(identity.userId());
        UserContext.setRoleId(identity.roleId());
        UserContext.setMerchantId(identity.merchantId());
        AiDiagnosticTrace.Session diagnostic = null;
        try {
            try {
                diagnostic = diagnostics.start(request.conversationId(), request.message());
            } catch (RuntimeException diagnosticError) {
                log.warn("AI诊断初始化失败，继续正常回答，类型={}", diagnosticError.getClass().getSimpleName());
            }
            stream.session(request.conversationId());
            // 只有管理员能收到平台链接，其他角色仍按原流程回答；正文不返回浏览器。
            if (diagnostic != null && Objects.equals(identity.roleId(), RoleConstants.SYSTEM_ADMIN)) {
                try {
                    stream.diagnostic(diagnostics.traceUrl(diagnostic));
                } catch (RuntimeException diagnosticError) {
                    log.warn("AI诊断链接生成失败，继续正常回答，类型={}", diagnosticError.getClass().getSimpleName());
                }
            }
            AiChatService.ChatResult result = aiChatService.chat(
                    request,
                    (agentName, toolName) -> stream.progress(progressMessage(agentName, toolName)),
                    stream::answerDelta
            );
            stream.execution(result.execution());
            AiDiagnosticTrace.event("chat.answer", Map.of("answer", result.answer() == null ? "" : result.answer()));
            stream.done();
        } catch (BusinessException exception) {
            AiDiagnosticTrace.event("chat.failure", Map.of("code", exception.getCode(), "message", String.valueOf(exception.getMessage())));
            stream.error(exception.getCode(), exception.getMessage());
        } catch (RuntimeException exception) {
            AiDiagnosticTrace.event("chat.failure", Map.of("type", exception.getClass().getSimpleName()));
            log.error("AI流式对话执行失败，会话={}", request.conversationId(), exception);
            stream.error(ErrorCode.INTERNAL_ERROR.getCode(), "AI服务暂时不可用，请稍后重试");
        } finally {
            try {
                diagnostics.finish(diagnostic);
            } catch (RuntimeException diagnosticError) {
                log.warn("AI诊断收尾失败，类型={}", diagnosticError.getClass().getSimpleName());
            } finally {
                try { release(identity.userId(), weight, acquired); }
                finally { UserContext.clear(); }
            }
        }
    }

    /** 进度由Java根据实际调用生成，不采用模型或工具结果中的文本。 */
    private String progressMessage(String agentName, String toolName) {
        return switch (toolName) {
            case "load_skill" -> "正在加载当前任务的工作流指导";
            case "search_knowledge" -> "正在查询相关业务知识";
            case "query_inventory_snapshot", "query_low_stock_alerts",
                 "query_expiry_alerts", "query_slow_moving" -> "正在查询库存情况";
            case "query_product_catalog" -> "正在查询商品目录";
            case "query_purchase_summary", "query_purchase_orders",
                 "query_purchase_in_transit", "query_purchase_order_detail" -> "正在查询采购数据";
            case "query_sales_summary", "query_sales_orders",
                 "query_sales_order_detail", "query_contract_list" -> "正在查询销售数据";
            case "query_analytics" -> "正在执行自定义分析查询";
            default -> "正在查询业务数据";
        };
    }

    /** 归还本轮容量和用户占用标记。 */
    private void release(Long userId, int weight, boolean acquired) {
        if (acquired) {
            aiCapacityService.release(weight);
        }
        aiCapacityService.leaveUser(userId);
    }

    /** 创建统一的 AI 容量不足异常。 */
    private BusinessException tooManyRequests(String message) {
        return new BusinessException(ErrorCode.TOO_MANY_REQUESTS.getCode(), message);
    }

    /** 清空指定会话的窗口消息和摘要。 */
    @Override
    public void clearConversation(String conversationId) {
        Long userId = UserContext.getUserId();
        if (userId == null) {
            throw new BusinessException(ErrorCode.UNAUTHORIZED);
        }
        if (!aiCapacityService.tryEnterUser(userId)) {
            throw tooManyRequests("上一个问题仍在处理中，请稍候");
        }
        try {
            aiChatService.clearConversation(conversationId);
        } finally {
            aiCapacityService.leaveUser(userId);
        }
    }

    /** 跨线程传播的可信身份快照。 */
    private record Identity(Long userId, Long roleId, Long merchantId) {
    }
}
