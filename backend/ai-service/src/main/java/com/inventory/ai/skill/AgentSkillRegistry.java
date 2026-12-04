package com.inventory.ai.skill;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 从 classpath 注册可信 Skill，拒绝模型传入任意文件路径。
 */
@Component
public class AgentSkillRegistry {

    private static final String SKILL_PROPERTIES_PATTERN = "classpath*:agent-skills/*/skill.properties";
    private static final int MAX_SKILLS = 16;
    private static final int MAX_SKILL_CONTENT_CHARACTERS = 16_000;
    private static final int MAX_TOTAL_CONTENT_CHARACTERS = 64_000;
    private static final int MAX_SKILL_NAME_CHARACTERS = 100;
    private static final int MAX_SKILL_DESCRIPTION_CHARACTERS = 500;
    private static final int MAX_SKILL_VERSION_CHARACTERS = 40;
    private static final int MAX_REQUIRED_TOOLS = 32;
    private static final Pattern SKILL_ID = Pattern.compile("[a-z][a-z0-9-]{0,63}");
    private static final Pattern TOOL_NAME = Pattern.compile("[a-z][a-z0-9_-]{0,99}");

    private final Map<String, SkillDefinition> definitions;
    /** 无论是否加载 Skill 都保持可见的工具；业务查询统一用 query_ 前缀。 */
    private static final Set<String> FREQUENT_TOOLS = Set.of("search_knowledge");

    /** 业务查询工具前缀：13 个预设查询常驻，避免每次先 load_skill。 */
    private static final String QUERY_TOOL_PREFIX = "query_";

    /**
     * Spring 启动时扫描 classpath 中固定目录的 Skill。
     */
    public AgentSkillRegistry() {
        this(new PathMatchingResourcePatternResolver());
    }

    /**
     * 供同包测试注入资源解析器，生产代码只使用固定 classpath 扫描规则。
     */
    AgentSkillRegistry(ResourcePatternResolver resourceResolver) {
        definitions = loadDefinitions(resourceResolver);
    }

    /**
     * 返回当前角色工具集合可以使用的 Skill；缺少任一依赖工具的 Skill 不会暴露。
     */
    public List<SkillDefinition> availableSkills(Set<String> allowedToolNames) {
        Set<String> allowed = allowedToolNames == null ? Set.of() : Set.copyOf(allowedToolNames);
        return definitions.values().stream()
                .filter(skill -> isAvailable(skill, allowed))
                .toList();
    }

    /**
     * 查找当前角色工具集合可以使用的指定 Skill。
     */
    public SkillDefinition findAvailable(String skillId, Set<String> allowedToolNames) {
        if (skillId == null || skillId.isBlank()) {
            return null;
        }
        SkillDefinition definition = definitions.get(skillId);
        if (definition == null) {
            return null;
        }
        Set<String> allowed = allowedToolNames == null ? Set.of() : Set.copyOf(allowedToolNames);
        return isAvailable(definition, allowed) ? definition : null;
    }

    /**
     * 必需工具决定能否加载；可选工具只影响加载后挂载哪些能力，不参与资格判定。
     *
     * <p>把可选工具也算作门槛会导致「角色缺一个增强工具就整份指导都拿不到」，
     * 例如采购没有执行类工具时连补货方法论都无法加载。</p>
     */
    private boolean isAvailable(SkillDefinition skill, Set<String> allowed) {
        return allowed.containsAll(skill.requiredTools());
    }

    /** 只延迟 Skill 声明的低频工具；高频及未纳入 Skill 的既有工具维持可见。 */
    public Set<String> initialToolNames(Set<String> allowed) {
        Set<String> initial = new LinkedHashSet<>(allowed);
        for (SkillDefinition skill : definitions.values()) {
            initial.removeAll(skill.requiredTools());
            initial.removeAll(skill.optionalTools());
        }
        allowed.stream()
                .filter(name -> FREQUENT_TOOLS.contains(name)
                        || name.startsWith(QUERY_TOOL_PREFIX))
                .forEach(initial::add);
        return Set.copyOf(initial);
    }

    /**
     * 渲染仅含元数据的目录，供加载工具说明模型可选择哪些 Skill。
     */
    public String renderCatalog(Set<String> allowedToolNames) {
        List<SkillDefinition> available = availableSkills(allowedToolNames);
        if (available.isEmpty()) {
            return "当前没有可加载的工作流。";
        }
        StringBuilder catalog = new StringBuilder();
        for (SkillDefinition skill : available) {
            if (catalog.length() > 0) {
                catalog.append('\n');
            }
            catalog.append("- ").append(skill.id())
                    .append("：").append(skill.name())
                    .append("；").append(skill.description());
        }
        return catalog.toString();
    }

    /**
     * 扫描固定目录并在应用启动阶段完成全部校验。
     */
    private Map<String, SkillDefinition> loadDefinitions(ResourcePatternResolver resourceResolver) {
        try {
            Resource[] resources = resourceResolver.getResources(SKILL_PROPERTIES_PATTERN);
            Arrays.sort(resources, Comparator.comparing(Resource::getDescription));
            if (resources.length > MAX_SKILLS) {
                throw new IllegalStateException("Skill 数量超过上限：" + MAX_SKILLS);
            }
            Map<String, SkillDefinition> loaded = new LinkedHashMap<>();
            int totalContentCharacters = 0;
            for (Resource resource : resources) {
                SkillDefinition definition = readDefinition(resource);
                if (loaded.putIfAbsent(definition.id(), definition) != null) {
                    throw new IllegalStateException("Skill id 重复：" + definition.id());
                }
                totalContentCharacters += definition.content().length();
                if (totalContentCharacters > MAX_TOTAL_CONTENT_CHARACTERS) {
                    throw new IllegalStateException("Skill 正文总长度超过上限：" + MAX_TOTAL_CONTENT_CHARACTERS);
                }
            }
            return Collections.unmodifiableMap(new LinkedHashMap<>(loaded));
        } catch (IOException exception) {
            throw new IllegalStateException("读取 Skill 定义失败", exception);
        }
    }

    /**
     * 从一个元数据文件及其同目录正文构造不可变 Skill 定义。
     */
    private SkillDefinition readDefinition(Resource propertiesResource) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = new InputStreamReader(propertiesResource.getInputStream(), StandardCharsets.UTF_8)) {
            properties.load(reader);
        }
        String id = required(properties, "id", propertiesResource, 64);
        if (!SKILL_ID.matcher(id).matches()) {
            throw new IllegalStateException("Skill id 不合法：" + id);
        }
        String name = required(properties, "name", propertiesResource, MAX_SKILL_NAME_CHARACTERS);
        String description = required(properties, "description", propertiesResource, MAX_SKILL_DESCRIPTION_CHARACTERS);
        String version = required(properties, "version", propertiesResource, MAX_SKILL_VERSION_CHARACTERS);
        if (!properties.containsKey("required-tools")) {
            throw new IllegalStateException("Skill 缺少 required-tools：" + propertiesResource.getDescription());
        }
        List<String> requiredTools = parseRequiredTools(properties.getProperty("required-tools"), propertiesResource);
        List<String> optionalTools = parseRequiredTools(properties.getProperty("optional-tools"), propertiesResource);
        Resource contentResource = propertiesResource.createRelative("SKILL.md");
        String content;
        try (Reader reader = new InputStreamReader(contentResource.getInputStream(), StandardCharsets.UTF_8)) {
            content = readAll(reader, id).trim();
        }
        if (content.isBlank()) {
            throw new IllegalStateException("Skill 正文为空：" + contentResource.getDescription());
        }
        return new SkillDefinition(id, name, description, version, requiredTools, optionalTools, content);
    }

    /**
     * 读取必填元数据并限制其长度，避免目录提示词被异常配置撑大。
     */
    private String required(Properties properties, String key, Resource resource, int maxCharacters) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Skill 缺少 " + key + "：" + resource.getDescription());
        }
        String normalized = value.trim();
        if (normalized.length() > maxCharacters) {
            throw new IllegalStateException("Skill " + key + " 长度超过上限：" + resource.getDescription());
        }
        return normalized;
    }

    /**
     * 解析逗号分隔的工具依赖，并按原顺序去重。
     */
    private List<String> parseRequiredTools(String rawValue, Resource resource) {
        if (rawValue == null || rawValue.isBlank()) {
            return List.of();
        }
        Set<String> tools = new LinkedHashSet<>();
        String[] values = rawValue.split(",", -1);
        if (values.length > MAX_REQUIRED_TOOLS) {
            throw new IllegalStateException("Skill required-tools 数量超过上限：" + resource.getDescription());
        }
        for (String value : values) {
            String toolName = value.trim();
            if (toolName.isBlank()) {
                throw new IllegalStateException("Skill required-tools 含空工具名：" + resource.getDescription());
            }
            if (!TOOL_NAME.matcher(toolName).matches()) {
                throw new IllegalStateException("Skill required-tools 工具名不合法：" + resource.getDescription());
            }
            tools.add(toolName);
        }
        return List.copyOf(new ArrayList<>(tools));
    }

    /**
     * 读取 UTF-8 正文，并在超过单个 Skill 容量时立即终止读取。
     */
    private String readAll(Reader reader, String skillId) throws IOException {
        StringBuilder result = new StringBuilder();
        char[] buffer = new char[4096];
        int read;
        while ((read = reader.read(buffer)) != -1) {
            if (result.length() + read > MAX_SKILL_CONTENT_CHARACTERS) {
                throw new IllegalStateException("Skill 正文长度超过上限：" + skillId);
            }
            result.append(buffer, 0, read);
        }
        return result.toString();
    }
}
