package com.inventory.ai.memory;

/**
 * 会话摘要存储接口。
 *
 * <p>摘要与消息窗口分离存储，删除会话时必须联动删除摘要。</p>
 */
public interface ChatMemorySummaryRepository {

    /**
     * 读取会话摘要，不存在返回 null。
     *
     * @param conversationId 会话记忆完整 key
     * @return 摘要文本或 null
     */
    String findSummary(String conversationId);

    /**
     * 保存或覆盖会话摘要。
     *
     * @param conversationId 会话记忆完整 key
     * @param summary        摘要文本
     */
    void saveSummary(String conversationId, String summary);
}
