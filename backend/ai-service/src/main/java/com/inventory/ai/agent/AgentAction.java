package com.inventory.ai.agent;

/** Agent 每一步允许返回的动作。 */
public enum AgentAction {
    CALL_TOOL,
    CALL_TOOLS,
    FINISH,
    ASK_USER
}
