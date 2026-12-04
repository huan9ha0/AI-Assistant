package com.inventory.ai.service;

import com.inventory.ai.dto.AiChatRequestDTO;

import java.util.List;
import com.inventory.ai.agent.AgentLoopExecutor.ProgressListener;

/**
 * AI对话服务
 * 负责企业进销存业务助手的基础对话能力
 */
public interface AiChatService {

    /**
     * 根据用户消息生成AI回答，并按会话ID读写记忆。
     *
     * @param request 用户消息或方案确认动作
     * @param progressListener 工具执行进度监听器
     * @param answerDeltaListener 最终回答片段监听器
     * @return 最终回答及可选执行状态
     */
    ChatResult chat(
            AiChatRequestDTO request,
            ProgressListener progressListener,
            AnswerDeltaListener answerDeltaListener
    );

    /**
     * 清空指定会话的记忆。
     *
     * @param conversationId 会话ID
     */
    void clearConversation(String conversationId);

    /** 一轮对话的内部结果，由SSE适配层转换为事件。 */
    record ChatResult(String answer, String conversationId, Control execution) {
    }

    /**
     * 执行状态事件。
     *
     * <p>AI 不再执行任何写操作，该字段保留用于兼容既有 SSE 契约，当前恒为 null。</p>
     */
    record Control(
            String executionId,
            int revision,
            String status,
            boolean confirmable,
            String confirmationText,
            List<Document> documents
    ) {
    }

    /** 前端只展示单据类型、业务编号和状态，不返回内部请求号或数据库ID。 */
    record Document(
            String type,
            String documentNo,
            String status
    ) {
    }

    /** 主 Agent 最终回答每产生一个片段就立即通知 SSE 适配层。 */
    @FunctionalInterface
    interface AnswerDeltaListener {
        AnswerDeltaListener NOOP = delta -> { };

        void onDelta(String delta);
    }
}
