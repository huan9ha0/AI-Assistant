package com.inventory.ai.service;

import com.inventory.ai.dto.AiChatRequestDTO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * AI 用户对话编排服务。
 */
public interface AiConversationService {

    /**
     * 将用户消息交给统一主 Agent，由模型按需调用知识、业务查询或调查工具。
     *
     * @param request 用户消息或方案确认动作
     * @return 持续推送进度和回答的SSE连接
     */
    SseEmitter stream(AiChatRequestDTO request);

    /**
     * 清空指定会话的记忆。
     *
     * @param conversationId 会话ID
     */
    void clearConversation(String conversationId);
}
