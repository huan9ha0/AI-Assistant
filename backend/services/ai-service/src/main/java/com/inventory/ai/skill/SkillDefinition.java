package com.inventory.ai.skill;

import java.util.List;

/**
 * 一个可按需加载的可信工作流定义。
 *
 * <p>正文只包含操作指导，不包含实时业务事实，也不授予任何业务权限。</p>
 */
public record SkillDefinition(
        String id,
        String name,
        String description,
        String version,
        List<String> requiredTools,
        List<String> optionalTools,
        String content
) {

    /**
     * 复制工具列表，避免调用方修改已注册的定义。
     */
    public SkillDefinition {
        requiredTools = List.copyOf(requiredTools);
        optionalTools = List.copyOf(optionalTools);
    }

    /** 兼容只有必需工具的工作流定义。 */
    public SkillDefinition(String id, String name, String description, String version,
                           List<String> requiredTools, String content) {
        this(id, name, description, version, requiredTools, List.of(), content);
    }
}
