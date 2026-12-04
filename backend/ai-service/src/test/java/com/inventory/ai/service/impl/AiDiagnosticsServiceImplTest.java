package com.inventory.ai.service.impl;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.diagnostics.LangfuseProperties;
import com.inventory.ai.diagnostics.LangfuseTraceExporter;
import com.inventory.ai.vo.AiDiagnosticsStatusVO;
import com.inventory.common.RoleConstants;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 诊断控制回归测试：权限、窗口、脱敏采集和故障隔离。 */
@ExtendWith(MockitoExtension.class)
class AiDiagnosticsServiceImplTest {
    @Mock
    private LangfuseTraceExporter exporter;
    @Mock
    private LangfuseProperties properties;

    @AfterEach
    void tearDown() {
        UserContext.clear();
        assertThat(AiDiagnosticTrace.current()).isNull();
    }

    @Test
    void shouldRejectStatusAndConfigureForNonAdmin() {
        UserContext.setRoleId(2L);
        AiDiagnosticsServiceImpl service = service();

        assertThatThrownBy(service::status).isInstanceOf(BusinessException.class)
                .hasMessageContaining("权限");
        assertThatThrownBy(() -> service.configure(true)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("权限");
        verifyNoInteractions(exporter, properties);
    }

    @Test
    void shouldKeepDefaultWindowClosedAndRejectUnconfiguredEnable() {
        UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
        when(exporter.isConfigured()).thenReturn(false);
        AiDiagnosticsServiceImpl service = service();

        assertThat(service.start(null, "问题")).isNull();
        assertThat(service.start("conversation", "问题")).isNull();
        assertThatThrownBy(() -> service.configure(true)).isInstanceOf(BusinessException.class)
                .hasMessageContaining("Langfuse尚未配置");
    }

    @Test
    void shouldCollectRequestForAnyRoleDuringTenMinuteWindowAndRedactIt() {
        when(exporter.isConfigured()).thenReturn(true);
        AiDiagnosticsServiceImpl service = service();
        UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
        AiDiagnosticsStatusVO status = service.configure(true);
        assertThat(status.enabled()).isTrue();

        UserContext.setRoleId(4L);
        AiDiagnosticTrace.Session session = service.start(null,
                "手机号 13912345678 token=secret-token");

        assertThat(session).isNotNull();
        AiDiagnosticTrace.Event request = session.snapshot().events().get(0);
        assertThat(request.type()).isEqualTo("chat.request");
        assertThat(request.fields().get("question").toString())
                .doesNotContain("13912345678", "secret-token");
        service.finish(session);
        verify(exporter).export(any(AiDiagnosticTrace.Trace.class));
    }

    @Test
    void shouldStopCollectingAfterDisable() {
        when(exporter.isConfigured()).thenReturn(true);
        AiDiagnosticsServiceImpl service = service();
        UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
        service.configure(true);
        service.configure(false);

        assertThat(service.start("conversation", "问题")).isNull();
    }

    @Test
    void shouldExportAndCloseSessionEvenWhenExporterFails() {
        when(exporter.isConfigured()).thenReturn(true);
        AiDiagnosticsServiceImpl service = service();
        UserContext.setRoleId(RoleConstants.SYSTEM_ADMIN);
        service.configure(true);
        AiDiagnosticTrace.Session session = service.start("conversation", "问题");
        doThrow(new RuntimeException("export failed")).when(exporter).export(any(AiDiagnosticTrace.Trace.class));

        service.finish(session);

        verify(exporter).export(any(AiDiagnosticTrace.Trace.class));
        assertThat(AiDiagnosticTrace.current()).isNull();
        session.record("after.close", Map.of("value", "ignored"));
        assertThat(session.snapshot().events()).hasSize(1);
    }

    private AiDiagnosticsServiceImpl service() {
        return new AiDiagnosticsServiceImpl(exporter, properties);
    }
}
