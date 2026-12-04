package com.inventory.ai.memory;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Redis 中保存的轻量会话消息记录。
 *
 * <p>只保存类型与文本，不保存 Spring AI 消息对象和元数据，
 * 避免不可序列化对象导致写入失败。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MemoryMessageRecord {

    /** 消息类型枚举名：USER / ASSISTANT。 */
    private String type;

    /** 消息文本。 */
    private String text;
}
