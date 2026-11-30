package com.inventory.ai.agent;

import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.ai.skill.SkillDefinition;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.Collection;

/**
 * 单次任务的工作记忆。
 *
 * <p>只存在于当前请求内，保存目标、会话背景、模型摘要和有来源的工具证据，
 * 不写入 Redis 会话历史。</p>
 */
public final class AgentWorkingMemory {

    private final String objective;
    private final String conversationContext;
    private final AgentLoopProperties properties;
    private final List<Evidence> evidence = new ArrayList<>();
    private final Set<CallSignature> executedCalls = new HashSet<>();
    private final Map<String, Integer> toolCallCounts = new HashMap<>();
    private final Map<String, String> unavailableTools = new LinkedHashMap<>();
    private final Map<String, Integer> parameterErrors = new HashMap<>();
    private final Map<String, SkillDefinition> activeSkills = new LinkedHashMap<>();
    private final Set<String> activeToolNames = new LinkedHashSet<>();
    private String skillFeedback;
    private final List<Message> nativeMessages = new ArrayList<>();
    private AssistantMessage pendingAssistant;
    private final Map<String, ToolResponseMessage.ToolResponse> pendingResponses = new LinkedHashMap<>();
    private String currentNativeCallId;
    private static final ObjectMapper ARGUMENT_MAPPER = new ObjectMapper();

    /** 证据列表只保留结果片段，全文只存在 nativeMessages 一处，避免双份占用。 */
    private static final int EVIDENCE_SNIPPET_CHARS = 800;

    /** 原生调用历史只在本任务内保存，保持 assistant 与所有 tool_call_id 成对。 */
    public List<Message> nativeMessages() {
        int count = nativeMessages.stream().filter(ToolResponseMessage.class::isInstance)
                .map(ToolResponseMessage.class::cast).mapToInt(message -> message.getResponses().size()).sum();
        int remaining = Math.max(properties.getMaxEvidenceCharacters(), count * 80);
        List<Message> bounded = new ArrayList<>(nativeMessages);
        // 只裁剪较早结果正文，保留每个调用 ID 和成功/失败说明，不能拆散 assistant/tool 消息对。
        for (int index = bounded.size() - 1; index >= 0; index--) {
            if (!(bounded.get(index) instanceof ToolResponseMessage message)) continue;
            List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>(message.getResponses());
            for (int item = responses.size() - 1; item >= 0; item--) {
                var response = responses.get(item);
                count--;
                int limit = Math.max(80, remaining - count * 80);
                String result = response.responseData();
                if (result.length() > limit) result = result.substring(0, Math.max(0, limit - 10)) + "\n[较早结果已截短]";
                remaining -= result.length();
                responses.set(item, new ToolResponseMessage.ToolResponse(response.id(), response.name(), result));
            }
            bounded.set(index, ToolResponseMessage.builder().responses(responses).build());
        }
        return List.copyOf(bounded);
    }

    /** 保存模型原始调用消息，不改写调用 ID、名称或参数。 */
    public void beginNativeRound(AssistantMessage assistant) {
        if (pendingAssistant != null) throw new IllegalStateException("上一轮工具结果尚未汇总");
        pendingAssistant = assistant;
        pendingResponses.clear();
        nativeMessages.add(assistant);
    }

    /** 主线程把成功、失败、跳过项统一回传；不因一项失败丢掉其他调用结果。 */
    public void completeNativeRound() {
        if (pendingAssistant == null) return;
        List<ToolResponseMessage.ToolResponse> responses = new ArrayList<>();
        for (var call : pendingAssistant.getToolCalls()) {
            responses.add(pendingResponses.getOrDefault(call.id(), new ToolResponseMessage.ToolResponse(
                    call.id(), call.name(), "失败：本项未执行，工具组合、挂载或预算不允许；请使用已有结果。")));
        }
        nativeMessages.add(ToolResponseMessage.builder().responses(responses).build());
        AiDiagnosticTrace.event("agent.native.toolResponses", Map.of("calls", responses.stream()
                .map(response -> Map.of("toolCallId", response.id(), "tool", response.name(),
                        "resultCharacters", response.responseData().length())).toList()));
        pendingAssistant = null;
        pendingResponses.clear();
        currentNativeCallId = null;
    }

    /** 仅由汇总主线程选择当前结果归属，重复参数也按实际 ID 回传。 */
    public void selectNativeCall(String id) {
        currentNativeCallId = id;
    }

    /** 原生结果历史已承载证据，不在普通提示词中重复附加工具 Schema 或全部结果。 */
    public String renderNativeContext() {
        return "用户目标：\n" + objective + "\n\n会话背景（仅供理解目标）：\n"
                + safe(conversationContext) + "\n\n" + renderActiveSkills();
    }

    /** 按名称和参数关联本轮结果；相同工具的不同参数不会因完成顺序而错配。 */
    private void captureNativeResult(String toolName, String arguments, String result) {
        if (pendingAssistant == null) return;
        for (var call : pendingAssistant.getToolCalls()) {
            if (!pendingResponses.containsKey(call.id()) && call.name().equals(toolName)
                    && (currentNativeCallId != null ? currentNativeCallId.equals(call.id())
                    : arguments == null || normalizedArguments(call.arguments()).equals(normalizedArguments(arguments)))) {
                pendingResponses.put(call.id(), new ToolResponseMessage.ToolResponse(call.id(), call.name(), result));
                return;
            }
        }
    }

    /** 仅规范比较 JSON 参数；非法参数仍原样留给执行层记录失败。 */
    private JsonNode normalizedArguments(String arguments) {
        try {
            JsonNode node = ARGUMENT_MAPPER.readTree(arguments);
            return node == null ? ARGUMENT_MAPPER.nullNode() : node;
        } catch (Exception ignored) {
            return ARGUMENT_MAPPER.getNodeFactory().textNode(arguments == null ? "" : arguments);
        }
    }

    public AgentWorkingMemory(
            String objective,
            String conversationContext,
            AgentLoopProperties properties
    ) {
        this.objective = objective;
        this.conversationContext = truncate(
                conversationContext,
                properties.getMaxConversationCharacters()
        );
        this.properties = properties;
    }

    /** 相同工具和相同参数在一轮任务中只执行一次。 */
    public boolean registerCall(String toolName, String arguments) {
        if (!executedCalls.add(new CallSignature(toolName, normalizedArguments(arguments)))) {
            return false;
        }
        toolCallCounts.merge(toolName, 1, Integer::sum);
        return true;
    }

    /** 返回该工具本轮已执行的次数。 */
    public int toolCallCount(String toolName) {
        return toolCallCounts.getOrDefault(toolName, 0);
    }

    /**
     * 激活本任务的可信 Skill；返回 true 表示该 Skill 已经加载。
     */
    public boolean activateSkill(SkillDefinition skill) {
        if (skill == null) {
            throw new IllegalArgumentException("Skill 不能为空");
        }
        if (activeSkills.containsKey(skill.id())) {
            return true;
        }
        activeSkills.put(skill.id(), skill);
        return false;
    }

    /**
     * 判断指定 Skill 是否已在本任务中激活。
     */
    public boolean hasSkill(String skillId) {
        return activeSkills.containsKey(skillId);
    }

    /**
     * 返回本任务已激活的 Skill id，保持首次加载顺序。
     */
    public Set<String> activeSkillIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(activeSkills.keySet()));
    }

    /** 主线程在任务开始或加载 Skill 后挂载已授权工具，不复制参数 Schema。 */
    public void activateTools(Collection<String> names) {
        activeToolNames.addAll(names);
    }

    /** 返回当前任务已挂载工具的快照。 */
    public Set<String> activeToolNames() {
        return Set.copyOf(activeToolNames);
    }

    /** 未挂载的工具不能直接执行。 */
    public boolean isToolActive(String name) {
        return activeToolNames.contains(name) && !unavailableTools.containsKey(name);
    }

    /** 不可恢复状态独立于证据截断保留，重新加载 Skill 不能恢复已停用能力。 */
    public void stopTool(String name, String reason) {
        unavailableTools.put(name, reason);
    }

    /** 执行层区分任务故障停用与尚未挂载。 */
    public boolean isToolStopped(String name) {
        return unavailableTools.containsKey(name);
    }

    /** 当前任务内重复相同参数错误时停止猜测，但不禁用其他参数的查询。 */
    public int recordParameterError(String name, String reason) {
        return parameterErrors.merge(name + "\n" + reason, 1, Integer::sum);
    }

    /** 重复调用优先引用已有成功证据；失败不能被包装成无匹配数据。 */
    public String duplicateFeedback(String name, String arguments) {
        for (int index = evidence.size() - 1; index >= 0; index--) {
            Evidence item = evidence.get(index);
            if (name.equals(item.toolName()) && normalizedArguments(arguments).equals(normalizedArguments(item.arguments()))) {
                return item.success() ? "重复调用未执行：已有成功结果 " + item.id() + "，请使用该结果，不要再次调用。"
                        : "重复调用未执行：已有失败结果 " + item.id() + "。" + item.result()
                        + "；不要重复原请求或猜测参数，缺少信息时询问用户。";
            }
        }
        return "重复调用未执行：本项已提交，请使用已有结果，不要重复调用。";
    }

    /**
     * 记录 Skill 加载结果，供下一次模型决策纠正选择；它不作为业务证据。
     */
    public void addSkillFeedback(String feedback) {
        if (feedback != null && !feedback.isBlank()) {
            skillFeedback = truncate(feedback.trim(), 1000);
            captureNativeResult("load_skill", null, skillFeedback);
        }
    }

    /**
     * 渲染独立的可信工作流指导；它不属于模型摘要或业务证据。
     */
    public String renderActiveSkills() {
        if (activeSkills.isEmpty() && unavailableTools.isEmpty() && (skillFeedback == null || skillFeedback.isBlank())) {
            return "";
        }
        StringBuilder content = new StringBuilder("已加载工作流指导（可信配置；不是业务事实）：\n");
        unavailableTools.forEach((name, reason) -> content.append("本任务不可用工具：")
                .append(name).append("；").append(reason).append("；停止尝试，不换工具绕过权限。\n"));
        activeSkills.values().forEach(skill -> content.append("[")
                .append(skill.name()).append(" / ").append(skill.id())
                .append(" / v").append(skill.version()).append("]\n")
                .append(skill.content()).append("\n\n"));
        if (skillFeedback != null && !skillFeedback.isBlank()) {
            content.append("Skill 加载反馈：\n");
            content.append("- ").append(skillFeedback).append('\n');
        }
        return content.toString();
    }

    /** 记录一次工具观察，并生成稳定的证据编号。 */
    public String addEvidence(
            String purpose,
            String toolName,
            String arguments,
            String result,
            boolean success
    ) {
        String id = "E" + (evidence.size() + 1);
        String visibleArguments = truncate(arguments, 2000);
        String nativeResult = truncate(result, properties.getMaxToolResultCharacters());
        String evidenceSnippet = truncate(result, EVIDENCE_SNIPPET_CHARS);
        captureNativeResult(toolName, arguments, (success ? "成功" : "失败") + " [" + id + "]：" + safe(nativeResult));
        evidence.add(new Evidence(
                id,
                purpose,
                toolName,
                visibleArguments,
                evidenceSnippet,
                success
        ));
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("evidenceId", id);
        fields.put("purpose", safe(purpose));
        fields.put("tool", safe(toolName));
        fields.put("success", success);
        fields.put("arguments", visibleArguments);
        fields.put("originalResultCharacters", result == null ? 0 : result.length());
        fields.put("nativeResultCharacters", nativeResult == null ? 0 : nativeResult.length());
        fields.put("evidenceSnippetCharacters", evidenceSnippet == null ? 0 : evidenceSnippet.length());
        if (isKnowledgeTool(toolName)) {
            fields.put("evidenceSnippet", evidenceSnippet);
        }
        AiDiagnosticTrace.event("agent.memory.evidence", fields);
        return id;
    }

    /** 只有知识检索结果可作为诊断证据保留正文，业务工具只记录长度等元数据。 */
    private boolean isKnowledgeTool(String toolName) {
        return "search_knowledge".equals(toolName);
    }

    private String truncate(String value, int maxCharacters) {
        if (value == null || value.length() <= maxCharacters) {
            return value;
        }
        return value.substring(0, maxCharacters) + "\n[内容已截断]";
    }

    private record CallSignature(String toolName, JsonNode arguments) { }

    private record Evidence(
            String id,
            String purpose,
            String toolName,
            String arguments,
            String result,
            boolean success
    ) {
    }


    public int evidenceCount() {
        return evidence.size();
    }



    private String safe(String value) {
        return value == null ? "" : value;
    }

}
