package com.inventory.ai.memory;

import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.memory.ChatMemoryRepository;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * 摘要式会话记忆。
 *
 * <p>窗口裁剪按 token 预算触发：累计上下文超过 {@code max-tokens} 时，
 * 把保留段（最近 {@code keep-recent-tokens}）之前的消息压缩成摘要。
 * 读取时返回“摘要（SystemMessage）+ 保留段消息”，兼顾长期上下文与 Token 预算。</p>
 *
 * <p>相对按消息条数裁剪的好处：条数与真实上下文开销无关，
 * 短消息会浪费摘要额度，长消息则可能单条就挤爆预算。</p>
 */
@Slf4j
@Component
public class SummarizingChatMemory implements ChatMemory {

    private final ChatMemoryRepository chatMemoryRepository;
    private final ChatMemorySummaryRepository summaryRepository;
    private final AiConversationSummarizer summarizer;
    private final AiMemoryProperties properties;

    public SummarizingChatMemory(
            ChatMemoryRepository chatMemoryRepository,
            ChatMemorySummaryRepository summaryRepository,
            AiConversationSummarizer summarizer,
            AiMemoryProperties properties
    ) {
        this.chatMemoryRepository = chatMemoryRepository;
        this.summaryRepository = summaryRepository;
        this.summarizer = summarizer;
        this.properties = properties;
    }

    @Override
    public void add(String conversationId, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return;
        }
        // 合并历史与本次消息，超预算部分压缩为摘要
        List<Message> merged = new ArrayList<>(
                chatMemoryRepository.findByConversationId(conversationId)
        );
        merged.addAll(messages);

        if (estimateTokens(merged) <= properties.getMaxTokens()) {
            chatMemoryRepository.saveAll(conversationId, merged);
            return;
        }

        int keepFrom = findKeepBoundary(merged);
        if (keepFrom <= 0) {
            // 保留段已经占满预算，没有可压缩的内容
            chatMemoryRepository.saveAll(conversationId, merged);
            return;
        }

        List<Message> toCompress = new ArrayList<>(merged.subList(0, keepFrom));
        List<Message> kept = new ArrayList<>(merged.subList(keepFrom, merged.size()));
        String existing = summaryRepository.findSummary(conversationId);
        String summary = summarizer.summarize(conversationId, existing, toCompress);
        if (summary.isBlank()) {
            // 摘要失败时保留完整窗口，下轮再试：宁可短暂超预算，也不丢历史
            log.warn("AI会话摘要为空，保留完整窗口等待重试，key={}", conversationId);
            chatMemoryRepository.saveAll(conversationId, merged);
            return;
        }
        summaryRepository.saveSummary(conversationId, summary);
        chatMemoryRepository.saveAll(conversationId, kept);
        log.debug("AI会话记忆已压缩，key={}，压缩 {} 条，保留 {} 条",
                conversationId, toCompress.size(), kept.size());
    }

    @Override
    public List<Message> get(String conversationId) {
        List<Message> window = chatMemoryRepository.findByConversationId(conversationId);
        String summary = summaryRepository.findSummary(conversationId);
        if (summary == null || summary.isBlank()) {
            return window;
        }
        // 摘要以 SystemMessage 注入，保留段消息维持原始细节
        List<Message> result = new ArrayList<>(window.size() + 1);
        result.add(new SystemMessage(
                "以下是本会话早期对话摘要，可作为上下文参考：\n" + summary
        ));
        result.addAll(window);
        return result;
    }

    @Override
    public void clear(String conversationId) {
        // 仓库删除会话时联动删除摘要
        chatMemoryRepository.deleteByConversationId(conversationId);
    }

    /**
     * 从尾部向前累计 token，返回保留段起点下标。
     *
     * <p>累计到 {@code keep-recent-tokens} 即停止，保证最近对话保持原文。</p>
     */
    private int findKeepBoundary(List<Message> messages) {
        int kept = 0;
        for (int i = messages.size() - 1; i >= 0; i--) {
            kept += estimateTokens(messages.get(i).getText());
            if (kept >= properties.getKeepRecentTokens()) {
                return i;
            }
        }
        return 0;
    }

    private static int estimateTokens(List<Message> messages) {
        int total = 0;
        for (Message message : messages) {
            total += estimateTokens(message.getText());
        }
        return total;
    }

    /** 中文按 2.5 字符/token 估算，与分块器口径保持一致。 */
    private static int estimateTokens(String text) {
        return text == null || text.isEmpty()
                ? 0
                : Math.max(1, (int) Math.ceil(text.length() / 2.5));
    }
}
