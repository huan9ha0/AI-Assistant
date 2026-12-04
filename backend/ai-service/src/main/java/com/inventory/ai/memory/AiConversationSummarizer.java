package com.inventory.ai.memory;

import com.inventory.ai.resilience.ExternalDependencyIsolationExecutor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.MessageType;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 会话摘要生成器。
 *
 * <p>使用不注册业务工具的无工具 ChatClient 把旧消息压缩为结构化摘要。
 * 首次压缩与迭代压缩使用不同模板：迭代模板要求保留已有摘要的全部信息，
 * 避免多轮压缩后早期结论被逐层稀释。</p>
 *
 * <p>生成失败或结果为空时返回空串，由调用方降级处理，不阻塞主流程。</p>
 */
@Slf4j
@Component
public class AiConversationSummarizer {

    private static final String INITIAL_TEMPLATE = "prompts/ai-summary-initial.st";
    private static final String UPDATE_TEMPLATE = "prompts/ai-summary-update.st";

    /** 工具调用参数单条上限，超出截断。 */
    private static final int TOOL_ARGUMENT_LIMIT = 200;

    /** 工具结果单条上限，超出截断，避免查询结果撑爆摘要请求。 */
    private static final int TOOL_RESULT_LIMIT = 600;

    private final ChatClient summaryChatClient;
    private final AiMemoryProperties properties;
    private final ExternalDependencyIsolationExecutor isolationExecutor;
    private final PromptTemplate initialTemplate;
    private final PromptTemplate updateTemplate;

    public AiConversationSummarizer(
            @Qualifier("aiSummaryChatClient") ChatClient summaryChatClient,
            AiMemoryProperties properties,
            ExternalDependencyIsolationExecutor isolationExecutor
    ) {
        this.summaryChatClient = summaryChatClient;
        this.properties = properties;
        this.isolationExecutor = isolationExecutor;
        // 模板在构造期加载一次，避免每轮对话读磁盘
        this.initialTemplate = new PromptTemplate(new ClassPathResource(INITIAL_TEMPLATE));
        this.updateTemplate = new PromptTemplate(new ClassPathResource(UPDATE_TEMPLATE));
    }

    /**
     * 生成会话摘要。
     *
     * @param conversationId  会话记忆完整 key，仅用于日志
     * @param previousSummary 已有摘要，为空表示首次压缩
     * @param messages        待压缩的旧消息
     * @return 摘要文本，生成失败时返回空串
     */
    public String summarize(String conversationId, String previousSummary, List<Message> messages) {
        if (messages == null || messages.isEmpty()) {
            return "";
        }
        String conversation = formatMessages(messages);
        boolean updating = previousSummary != null && !previousSummary.isBlank();
        // 占位符通过 param 注入而非字符串拼接，避免业务文本里的花括号被模板引擎解析
        String userText = updating
                ? updateTemplate.render(Map.of(
                        "previousSummary", previousSummary,
                        "conversation", conversation))
                : initialTemplate.render(Map.of("conversation", conversation));
        try {
            String content = isolationExecutor.executeAiProvider(() -> summaryChatClient.prompt()
                    .user(userText)
                    .call()
                    .content());
            if (content == null || content.isBlank()) {
                log.warn("AI会话摘要生成为空，key={}", conversationId);
                return "";
            }
            // 摘要长度预算：超出上限直接截断，控制后续注入成本
            if (content.length() > properties.getSummaryMaxCharacters()) {
                return content.substring(0, properties.getSummaryMaxCharacters());
            }
            return content;
        } catch (Exception e) {
            // 摘要失败不阻塞主流程，调用方保留原窗口等待下轮重试
            log.warn("AI会话摘要生成失败，key={}", conversationId, e);
            return "";
        }
    }

    /**
     * 把消息序列化为可压缩文本。
     *
     * <p>加前缀标记说话方，防止摘要模型把这段文本当成需要继续的对话；
     * 工具调用与结果按名称+截断内容记录，保留“查过什么、得到什么”的线索。</p>
     */
    private String formatMessages(List<Message> messages) {
        StringBuilder builder = new StringBuilder();
        for (Message message : messages) {
            MessageType type = message.getMessageType();
            if (type == MessageType.USER) {
                builder.append("[用户]: ").append(nullSafe(message.getText())).append('\n');
                continue;
            }
            if (message instanceof AssistantMessage assistant) {
                builder.append("[助手]: ").append(nullSafe(assistant.getText())).append('\n');
                List<AssistantMessage.ToolCall> calls = assistant.getToolCalls();
                if (calls != null && !calls.isEmpty()) {
                    builder.append("[工具调用]: ")
                            .append(calls.stream()
                                    .map(call -> call.name() + "("
                                            + abbreviate(call.arguments(), TOOL_ARGUMENT_LIMIT) + ")")
                                    .collect(Collectors.joining("; ")))
                            .append('\n');
                }
                continue;
            }
            if (message instanceof ToolResponseMessage response) {
                builder.append("[数据结果]: ")
                        .append(response.getResponses().stream()
                                .map(item -> item.name() + "="
                                        + abbreviate(item.responseData(), TOOL_RESULT_LIMIT))
                                .collect(Collectors.joining("; ")))
                        .append('\n');
                continue;
            }
            builder.append("[其他]: ").append(nullSafe(message.getText())).append('\n');
        }
        return builder.toString();
    }

    /** 截断超长文本并标注截断量，让摘要模型知道此处不完整。 */
    private static String abbreviate(String text, int limit) {
        if (text == null) {
            return "";
        }
        if (text.length() <= limit) {
            return text;
        }
        return text.substring(0, limit) + "…（截断 " + (text.length() - limit) + " 字）";
    }

    private static String nullSafe(String text) {
        return text == null ? "" : text;
    }
}
