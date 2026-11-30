package com.inventory.ai.evaluation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 待人工校准的两项标尺。任务裁判只看题目、答案和参考事实。 */
final class MinimalAgentJudge {
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION);
    private static final String MARKDOWN = markdown();

    static final String SYSTEM = section("通用要求");
    static final String TASK = section("任务完成度");
    static final String PATH = section("路径合理性");

    private static String markdown() {
        try (var input = new org.springframework.core.io.ClassPathResource("agent-evaluation/rubric.md").getInputStream()) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        } catch (IOException error) {
            throw new IllegalStateException("无法读取评分原文", error);
        }
    }

    /** 评分原文的版本号，用于区分历史运行各自依据的标准。 */
    static String version() {
        var matcher = java.util.regex.Pattern.compile("(?m)^版本：\\s*(\\S+)\\s*$").matcher(MARKDOWN);
        if (!matcher.find()) throw new IllegalStateException("评分原文缺少版本行：版本：xxx");
        return matcher.group(1);
    }

    private static String section(String title) {
        String heading = "## " + title + "\n\n```text\n";
        int start = MARKDOWN.indexOf(heading);
        int end = start < 0 ? -1 : MARKDOWN.indexOf("\n```", start + heading.length());
        if (end < 0) throw new IllegalStateException("未找到评分原文：" + title);
        return MARKDOWN.substring(start + heading.length(), end) + "\n";
    }

    private MinimalAgentJudge() { }

    static Verdict parse(String raw) {
        if (raw == null || raw.isBlank()) throw new IllegalArgumentException("裁判结果为空");
        JsonNode root;
        try {
            root = MAPPER.readTree(raw);
        } catch (com.fasterxml.jackson.core.JsonProcessingException exception) {
            throw new IllegalArgumentException("裁判结果不是严格 JSON", exception);
        }
        if (root == null || !root.isObject() || root.size() != 2) {
            throw new IllegalArgumentException("裁判结果必须恰好包含 score、reason");
        }
        JsonNode score = root.path("score");
        JsonNode reason = root.path("reason");
        if (!score.isIntegralNumber() || !score.canConvertToInt()
                || score.intValue() < 0 || score.intValue() > 2
                || !reason.isTextual() || reason.asText().isBlank()) {
            throw new IllegalArgumentException("裁判分数或理由不合法");
        }
        return new Verdict(score.intValue(), reason.asText());
    }

    record Verdict(int score, String reason) { }
}
