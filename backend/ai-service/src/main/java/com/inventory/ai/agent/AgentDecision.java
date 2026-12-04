package com.inventory.ai.agent;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/**
 * 模型单步决策。
 *
 * @param action 动作类型
 * @param purpose 本步目的，供执行轨迹和下一步判断使用
 * @param toolName CALL_TOOL 时的工具名
 * @param toolArguments CALL_TOOL 时的 JSON 参数对象
 * @param answer FINISH 或 ASK_USER 时返回给用户的文本
 * @param calls CALL_TOOLS 时的工具调用列表
 * @param parallel CALL_TOOLS 时是否允许并行执行
 */
public record AgentDecision(
        AgentAction action,
        String purpose,
        String toolName,
        JsonNode toolArguments,
        String answer,
        List<ToolCall> calls,
        Boolean parallel,
        String toolCallId
) {

    /** Java 内部动作兼容构造；原生调用 ID 不来自普通提示词字段。 */
    public AgentDecision(AgentAction action, String purpose, String toolName, JsonNode toolArguments,
                         String answer, List<ToolCall> calls, Boolean parallel) {
        this(action, purpose, toolName, toolArguments, answer, calls, parallel, null);
    }

    /** 批量工具调用中的单项请求。 */
    public record ToolCall(String purpose, String toolName, JsonNode toolArguments, String id) {
        public ToolCall(String purpose, String toolName, JsonNode toolArguments) {
            this(purpose, toolName, toolArguments, null);
        }
    }
}
