package com.inventory.ai.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.mcp.SyncMcpToolCallbackProvider;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 统一经 MCP 执行只读 SQL。
 *
 * <p>所有业务数据查询都走 DBHub MCP，复用其只读模式、行数上限与超时控制，
 * 应用侧不再直连数据库。</p>
 */
@Slf4j
@Component
public class McpSqlExecutor {

    private final Map<String, ToolCallback> callbacks = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public McpSqlExecutor(SyncMcpToolCallbackProvider provider, ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        for (ToolCallback callback : provider.getToolCallbacks()) {
            callbacks.putIfAbsent(callback.getToolDefinition().name(), callback);
        }
        log.info("MCP SQL 执行器就绪，可用工具：{}", callbacks.keySet());
    }

    /**
     * 在指定数据源上执行只读 SQL。
     *
     * @param source dbhub 数据源 id，例如 sales_db
     * @param sql    已绑定参数的只读 SQL
     * @return 查询结果行（保持列顺序）
     */
    public List<Map<String, Object>> query(String source, String sql) {
        String toolName = "execute_sql_" + source;
        ToolCallback callback = callbacks.get(toolName);
        if (callback == null) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR.getCode(),
                    "数据源不可用：" + source + "（缺少 MCP 工具 " + toolName + "）");
        }

        String arguments;
        try {
            arguments = objectMapper.writeValueAsString(Map.of("sql", sql));
        } catch (Exception exception) {
            throw new BusinessException(ErrorCode.INTERNAL_ERROR.getCode(), "SQL 参数序列化失败");
        }

        String raw;
        try {
            raw = callback.call(arguments);
        } catch (RuntimeException exception) {
            log.warn("MCP 执行失败，source={}", source, exception);
            throw new BusinessException(ErrorCode.SERVICE_UNAVAILABLE.getCode(), "数据查询服务暂时不可用");
        }
        return parse(source, raw);
    }

    /** 解析 DBHub 返回结构：{success, data.statements[0].rows[]}。 */
    private List<Map<String, Object>> parse(String source, String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        JsonNode root;
        try {
            // Spring AI 的 MCP 工具返回 [{"text":"<payload>"}]，先解包再解析负载
            JsonNode parsed = objectMapper.readTree(raw);
            if (parsed.isArray() && !parsed.isEmpty()) {
                parsed = parsed.get(0).path("text");
            }
            root = parsed.isTextual() ? objectMapper.readTree(parsed.asText()) : parsed;
        } catch (Exception exception) {
            log.warn("MCP 返回内容无法解析，source={}, raw={}", source, truncate(raw));
            throw new BusinessException(ErrorCode.INTERNAL_ERROR.getCode(), "查询结果解析失败");
        }

        if (!root.path("success").asBoolean(false)) {
            String error = root.path("error").asText("未知错误");
            String code = root.path("code").asText("");
            log.warn("MCP 查询被拒绝，source={}, raw={}", source, truncate(raw));
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(),
                    "查询被拒绝：" + error + (code.isBlank() ? "" : "（" + code + "）"));
        }

        JsonNode statements = root.path("data").path("statements");
        if (!statements.isArray() || statements.isEmpty()) {
            return List.of();
        }
        JsonNode rows = statements.get(0).path("rows");
        if (!rows.isArray()) {
            return List.of();
        }

        List<Map<String, Object>> result = new ArrayList<>(rows.size());
        for (JsonNode row : rows) {
            Map<String, Object> mapped = new LinkedHashMap<>();
            Iterator<Map.Entry<String, JsonNode>> fields = row.fields();
            while (fields.hasNext()) {
                Map.Entry<String, JsonNode> entry = fields.next();
                JsonNode value = entry.getValue();
                mapped.put(entry.getKey(), value.isNull() ? null : repairMojibake(value.asText()));
            }
            result.add(mapped);
        }
        return result;
    }

    /**
     * 修复 UTF-8 被按 Latin-1 解码产生的乱码。
     *
     * <p>DBHub 读取 MySQL 的字符串时会把 UTF-8 字节当作 Latin-1 解码（即使连接 charset 为 utf8mb4），
     * 导致中文变成 "æ˜¾ç¤ºå™¨" 形态。这里做一次无损回转：仅当全部字符都在 Latin-1 范围内、
     * 且按 UTF-8 重新解码成功时替换，正常文本保持不变。</p>
     */
    private String repairMojibake(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        for (int index = 0; index < value.length(); index++) {
            if (value.charAt(index) > 0xFF) {
                return value;
            }
        }
        String decoded = new String(value.getBytes(StandardCharsets.ISO_8859_1), StandardCharsets.UTF_8);
        return decoded.equals(value) || decoded.contains("\uFFFD") ? value : decoded;
    }

    private String truncate(String text) {
        return text.length() <= 500 ? text : text.substring(0, 500) + "...";
    }
}
