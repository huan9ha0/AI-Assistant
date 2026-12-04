package com.inventory.ai.service.impl;

import com.inventory.ai.admission.AiAdmissionProperties;
import com.inventory.ai.admission.AiCapacityService;
import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.service.AiChatService;
import com.inventory.ai.service.AiDiagnosticsService;
import com.inventory.common.UserContext;
import com.inventory.common.exception.BusinessException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.task.SyncTaskExecutor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.concurrent.ScheduledExecutorService;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AiConversationServiceImplTest {
    @Mock AiChatService aiChatService;
    @Mock AiCapacityService aiCapacityService;
    @Mock ScheduledExecutorService heartbeatScheduler;
    @Mock AiDiagnosticsService diagnostics;
    private AiAdmissionProperties properties;
    private AiConversationServiceImpl service;

    @BeforeEach void setUp() {
        properties = new AiAdmissionProperties();
        when(aiCapacityService.tryEnterUser(anyLong())).thenReturn(true);
        lenient().when(heartbeatScheduler.scheduleAtFixedRate(
                any(Runnable.class), anyLong(), anyLong(), any())).thenReturn(null);
        service = new AiConversationServiceImpl(aiChatService, aiCapacityService, properties,
                new SyncTaskExecutor(), heartbeatScheduler, diagnostics);
        UserContext.setUserId(1L);
    }

    @AfterEach void tearDown() { UserContext.clear(); }

    @Test void streamAcquiresAndReleasesAgentCapacity() {
        when(aiCapacityService.tryAcquire(properties.getAgentWeight())).thenReturn(true);
        when(aiChatService.chat(any(AiChatRequestDTO.class), any(), any())).thenAnswer(invocation -> {
            AiChatService.AnswerDeltaListener listener = invocation.getArgument(2);
            listener.onDelta("结果");
            return new AiChatService.ChatResult("结果", "c1", null);
        });
        SseEmitter emitter = service.stream(new AiChatRequestDTO("查询库存", "c1", null, null, null));
        verify(aiChatService).chat(
                eq(new AiChatRequestDTO("查询库存", "c1", null, null, null)), any(), any());
        verify(aiCapacityService).tryAcquire(properties.getAgentWeight());
        verify(aiCapacityService).release(properties.getAgentWeight());
        verify(aiCapacityService).leaveUser(1L);
        verify(heartbeatScheduler).scheduleAtFixedRate(any(Runnable.class), anyLong(), anyLong(), any());
    }

    @Test void releasesUserWhenAgentFails() {
        when(aiCapacityService.tryAcquire(properties.getAgentWeight())).thenReturn(true);
        when(aiChatService.chat(any(AiChatRequestDTO.class), any(), any()))
                .thenThrow(new RuntimeException("x"));
        service.stream(new AiChatRequestDTO("失败", "c1", null, null, null));
        verify(aiCapacityService).release(properties.getAgentWeight());
        verify(aiCapacityService).leaveUser(1L);
    }

    @Test void diagnosticFailureDoesNotPreventAnswerOrCapacityCleanup() {
        when(aiCapacityService.tryAcquire(properties.getAgentWeight())).thenReturn(true);
        when(diagnostics.start(anyString(), anyString())).thenThrow(new IllegalStateException("诊断不可用"));
        doThrow(new IllegalStateException("导出不可用")).when(diagnostics).finish(null);
        when(aiChatService.chat(any(AiChatRequestDTO.class), any(), any()))
                .thenReturn(new AiChatService.ChatResult("正常回答", "c1", null));
        service.stream(new AiChatRequestDTO("问题", "c1", null, null, null));
        verify(aiChatService).chat(any(AiChatRequestDTO.class), any(), any());
        verify(aiCapacityService).release(properties.getAgentWeight());
        verify(aiCapacityService).leaveUser(1L);
    }

    @Test void rejectsWhenAgentCapacityUnavailableAndReleasesUserMarker() {
        when(aiCapacityService.tryAcquire(anyInt())).thenReturn(false);
        assertThrows(BusinessException.class, () -> service.stream(
                new AiChatRequestDTO("查询库存", "c1", null, null, null)));
        verify(aiCapacityService, never()).release(anyInt());
        verify(aiCapacityService).leaveUser(1L);
        verifyNoInteractions(aiChatService);
    }
}
