package com.inventory.ai.service.impl;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.diagnostics.LangfuseProperties;
import com.inventory.ai.diagnostics.LangfuseTraceExporter;
import com.inventory.ai.service.AiDiagnosticsService;
import com.inventory.ai.vo.AiDiagnosticsStatusVO;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/** 单实例本地诊断窗口；重启默认关闭，不写业务数据库、不改变权限或模型决策。 */
@Service
@Slf4j
@RequiredArgsConstructor
public class AiDiagnosticsServiceImpl implements AiDiagnosticsService {
    private final LangfuseTraceExporter exporter;
    private final LangfuseProperties properties;
    private final AtomicReference<Instant> enabledUntil = new AtomicReference<>(Instant.EPOCH);

    /** 只有可信系统管理员可查看配置及诊断状态。 */
    @Override
    public AiDiagnosticsStatusVO status() {
        ensureAdmin();
        return currentStatus();
    }

    /** 开启十分钟诊断窗口，覆盖该实例后续各角色的请求，便于复现权限问题。 */
    @Override
    public AiDiagnosticsStatusVO configure(boolean enabled) {
        ensureAdmin();
        if (enabled && !exporter.isConfigured()) {
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE.getCode(), "Langfuse尚未配置，请先启动诊断平台并配置连接");
        }
        enabledUntil.set(enabled ? Instant.now().plus(10, ChronoUnit.MINUTES) : Instant.EPOCH);
        log.info("AI诊断窗口已{}", enabled ? "开启（十分钟）" : "关闭");
        return currentStatus();
    }

    /** 在真正执行聊天的线程创建会话，关闭时不复制用户正文。 */
    @Override
    public AiDiagnosticTrace.Session start(String conversationId, String question) {
        if (!exporter.isConfigured() || !Instant.now().isBefore(enabledUntil.get())) {
            return null;
        }
        AiDiagnosticTrace.Session session = null;
        try {
            session = AiDiagnosticTrace.open("AI对话");
            session.record("chat.request", Map.of("conversationId", conversationId == null ? "" : conversationId,
                    "question", question == null ? "" : question,
                    "role", String.valueOf(UserContext.getRoleId())));
            return session;
        } catch (RuntimeException exception) {
            if (session != null) session.close();
            log.warn("AI诊断创建失败，类型={}", exception.getClass().getSimpleName());
            return null;
        }
    }

    /** 返回平台页面链接，不暴露诊断正文或访问密钥。 */
    @Override
    public String traceUrl(AiDiagnosticTrace.Session session) {
        return exporter.traceUrl(session.snapshot().traceId());
    }

    /** 只投递后台上报任务；诊断故障不能影响响应或上下文清理。 */
    @Override
    public void finish(AiDiagnosticTrace.Session session) {
        if (session == null) return;
        try {
            exporter.export(session.snapshot());
        } catch (RuntimeException exception) {
            log.warn("AI诊断投递失败，类型={}", exception.getClass().getSimpleName());
        } finally {
            session.close();
        }
    }

    /** 对外状态不包含凭据，过期即自动表现为关闭。 */
    private AiDiagnosticsStatusVO currentStatus() {
        boolean configured = exporter.isConfigured();
        Instant expires = enabledUntil.get();
        boolean enabled = configured && Instant.now().isBefore(expires);
        return new AiDiagnosticsStatusVO(configured, enabled, enabled ? expires : null,
                configured ? properties.getBaseUrl() : null);
    }

    /** 即使绕过Controller注解，业务层仍拒绝非管理员控制诊断。 */
    private void ensureAdmin() {
        if (!Objects.equals(UserContext.getRoleId(), RoleConstants.SYSTEM_ADMIN)) {
            throw new BusinessException(ErrorCode.FORBIDDEN);
        }
    }
}
