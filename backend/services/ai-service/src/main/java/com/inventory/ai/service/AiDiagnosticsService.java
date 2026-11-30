package com.inventory.ai.service;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.vo.AiDiagnosticsStatusVO;

/** 按需诊断采集控制，与聊天回答和业务执行解耦。 */
public interface AiDiagnosticsService {
    AiDiagnosticsStatusVO status();
    AiDiagnosticsStatusVO configure(boolean enabled);
    AiDiagnosticTrace.Session start(String conversationId, String question);
    String traceUrl(AiDiagnosticTrace.Session session);
    void finish(AiDiagnosticTrace.Session session);
}
