package com.inventory.ai.skill;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import com.inventory.ai.agent.AgentWorkingMemory;
import com.inventory.ai.diagnostics.AiDiagnosticTrace;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * 当前任务加载可信工作流的 ToolCallback。
 *
 * <p>只接受已注册的 Skill id；加载指导不会增加业务权限，业务工具仍由 Java 侧校验。</p>
 */
public final class AgentSkillTool implements ToolCallback {

    private static final String TOOL_NAME = "load_skill";
    private final AgentSkillRegistry registry;
    private final AgentWorkingMemory memory;
    private final ObjectMapper objectMapper;
    private final ObjectReader argumentsReader;
    private final Set<String> allowedToolNames;
    private final ToolDefinition definition;

    /**
     * 创建绑定单次 Agent 任务的 Skill 加载工具。
     */
    public AgentSkillTool(
            AgentSkillRegistry registry,
            AgentWorkingMemory memory,
            ObjectMapper objectMapper,
            Set<String> allowedToolNames
    ) {
        this.registry = registry;
        this.memory = memory;
        this.objectMapper = objectMapper;
        this.argumentsReader = objectMapper.reader()
                .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
        this.allowedToolNames = allowedToolNames == null ? Set.of() : Set.copyOf(allowedToolNames);
        this.definition = ToolDefinition.builder()
                .name(TOOL_NAME)
                .description("按需加载当前任务需要的可信工作流指导。可加载目录：\n"
                        + registry.renderCatalog(this.allowedToolNames)
                        + "\n只在确实需要对应工作流时调用；重复加载不会重复附加正文。")
                .inputSchema(buildInputSchema())
                .build();
    }

    /**
     * 返回固定且严格的工具定义。
     */
    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    /**
     * 严格解析单个 skillId 并激活本任务的可信指导。
     */
    @Override
    public String call(String arguments) {
        String skillId = parseSkillId(arguments);
        SkillDefinition skill = registry.findAvailable(skillId, allowedToolNames);
        if (skill == null) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "Skill 不存在或当前无权使用：" + skillId);
        }
        boolean reused = memory.activateSkill(skill);
        Set<String> mountedTools = new java.util.LinkedHashSet<>(skill.requiredTools());
        mountedTools.addAll(skill.optionalTools());
        mountedTools.retainAll(allowedToolNames);
        memory.activateTools(mountedTools);
        Map<String, Object> fields = new LinkedHashMap<>();
        fields.put("id", skill.id());
        fields.put("version", skill.version());
        fields.put("reused", reused);
        fields.put("contentCharacters", skill.content().length());
        fields.put("mountedTools", mountedTools);
        AiDiagnosticTrace.event("agent.skill.loaded", fields);
        return reused ? "Skill 已加载，无需重复加载：" + skill.name()
                : "Skill 已加载：" + skill.name() + "。后续请按该工作流继续。";
    }

    /**
     * 根据当前角色可用目录生成禁止额外字段的 JSON Schema。
     */
    private String buildInputSchema() {
        String enumValues = registry.availableSkills(allowedToolNames).stream()
                .map(SkillDefinition::id)
                .map(this::writeJsonString)
                .reduce((left, right) -> left + "," + right)
                .orElse("");
        return "{\"type\":\"object\",\"properties\":{\"skillId\":{\"type\":\"string\",\"enum\":["
                + enumValues + "]}},\"required\":[\"skillId\"],\"additionalProperties\":false}";
    }

    /**
     * 使用 ObjectMapper 转义枚举值，避免元数据破坏 Schema。
     */
    private String writeJsonString(String value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Skill 参数定义生成失败", exception);
        }
    }

    /**
     * 仅接受包含一个字符串 skillId 的 JSON 对象。
     */
    private String parseSkillId(String arguments) {
        try {
            JsonNode root = argumentsReader.readTree(arguments);
            if (root == null || !root.isObject() || root.size() != 1 || !root.has("skillId")
                    || !root.get("skillId").isTextual() || root.get("skillId").asText().isBlank()) {
                throw invalidArguments();
            }
            Iterator<String> fieldNames = root.fieldNames();
            if (!fieldNames.hasNext() || !"skillId".equals(fieldNames.next()) || fieldNames.hasNext()) {
                throw invalidArguments();
            }
            return root.get("skillId").asText().trim();
        } catch (JsonProcessingException exception) {
            throw invalidArguments();
        }
    }

    /**
     * 构造对模型可读的统一参数错误。
     */
    private BusinessException invalidArguments() {
        return new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "load_skill 只接受一个非空字符串字段 skillId");
    }
}
