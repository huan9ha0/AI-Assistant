package com.inventory.ai.controller;

import com.inventory.ai.dto.AiChatRequestDTO;
import com.inventory.ai.service.AiConversationService;
import com.inventory.common.Result;
import com.inventory.common.RequireRole;
import com.inventory.common.RoleConstants;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.http.MediaType;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI业务助手Controller
 * 提供通用业务问答和问题分析接口
 */
@RestController
@RequestMapping("/api/ai")
@RequiredArgsConstructor
public class AiChatController {

    private final AiConversationService aiConversationService;

    /**
     * 持续推送Agent进度和最终回答
     *
     * @param request AI对话请求
     * @return SSE事件流
     */
    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @RequireRole({RoleConstants.SYSTEM_ADMIN, RoleConstants.PURCHASE_ADMIN,
            RoleConstants.SALES, RoleConstants.MERCHANT_USER})
    public SseEmitter chat(@Valid @RequestBody AiChatRequestDTO request,
                           HttpServletResponse response) {
        response.setHeader("Cache-Control", "no-cache");
        response.setHeader("X-Accel-Buffering", "no");
        return aiConversationService.stream(request);
    }

    /**
     * 清空指定会话的记忆
     */
    @DeleteMapping("/chat/memory")
    @RequireRole({RoleConstants.SYSTEM_ADMIN, RoleConstants.PURCHASE_ADMIN,
            RoleConstants.SALES, RoleConstants.MERCHANT_USER})
    public Result<Void> clearConversation(
            @RequestParam("conversationId") String conversationId
    ) {
        aiConversationService.clearConversation(conversationId);
        return Result.ok(null);
    }
}
