package com.inventory.ai.rag;

import com.inventory.common.exception.BusinessException;
import com.inventory.common.exception.ErrorCode;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 本地整理主 Agent 提供的检索问题，不再调用独立改写模型。
 *
 * <p>主问题固定排在第一项；补充问题经过数量、长度、去重和角色主体校验后参与检索。</p>
 */
@Component
@EnableConfigurationProperties(KnowledgeSearchProperties.class)
public class KnowledgeMultiQueryGenerator {

    private static final int MAX_QUESTION_LENGTH = 500;
    private static final int MAX_ADDITIONAL_QUERY_COUNT = 2;
    private static final int MAX_ADDITIONAL_QUERY_LENGTH = 200;

    private final KnowledgeSearchProperties properties;

    public KnowledgeMultiQueryGenerator(KnowledgeSearchProperties properties) {
        this.properties = properties;
    }

    /**
     * 整理主问题与可选补充问题，返回实际参与检索的有序查询列表。
     */
    public MultiQueryResult generate(String question, List<String> additionalQueries) {
        String primary = validateAndNormalizeQuestion(question);
        List<String> normalizedAdditionalQueries = normalizeAdditionalQueries(additionalQueries);
        List<String> variants = validatedVariants(primary, normalizedAdditionalQueries);
        return new MultiQueryResult(buildQueries(primary, variants), null);
    }

    /** 校验主问题，保护绕过 Tool 直接调用 Service 的入口。 */
    private String validateAndNormalizeQuestion(String question) {
        if (question == null || question.isBlank()) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "知识检索问题不能为空");
        }
        String normalized = question.trim();
        if (normalized.length() > MAX_QUESTION_LENGTH) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "知识检索问题不能超过500个字符");
        }
        return normalized;
    }

    /**
     * 在检索查询整理入口统一校验并规范化补充问题。
     */
    private List<String> normalizeAdditionalQueries(List<String> additionalQueries) {
        if (additionalQueries == null) {
            return null;
        }
        if (additionalQueries.size() > MAX_ADDITIONAL_QUERY_COUNT) {
            throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "补充检索问题最多2条");
        }
        Set<String> normalized = new LinkedHashSet<>();
        for (String query : additionalQueries) {
            if (query == null || query.isBlank()) {
                continue;
            }
            if (query.length() > MAX_ADDITIONAL_QUERY_LENGTH) {
                throw new BusinessException(ErrorCode.PARAM_ERROR.getCode(), "补充检索问题不能超过200个字符");
            }
            normalized.add(query.trim());
        }
        return List.copyOf(normalized);
    }

    /** 校验并过滤补充问题：非空、去重、不更换角色主体。 */
    List<String> validatedVariants(String question, List<String> additionalQueries) {
        if (additionalQueries == null || additionalQueries.isEmpty()) {
            return List.of();
        }
        int variantLimit = Math.min(MAX_ADDITIONAL_QUERY_COUNT, Math.max(0, properties.getQueryVariants()));
        if (variantLimit == 0) {
            return List.of();
        }
        Set<String> accepted = new LinkedHashSet<>();
        for (String variant : additionalQueries) {
            if (variant == null || variant.isBlank()) {
                continue;
            }
            String trimmed = variant.trim();
            if (trimmed.equals(question) || violatesRoleSubject(question, trimmed)) {
                continue;
            }
            accepted.add(trimmed);
            if (accepted.size() >= variantLimit) {
                break;
            }
        }
        return List.copyOf(accepted);
    }

    /** 主问题 + 补充问题合并去重，主问题固定排在第一项。 */
    List<String> buildQueries(String question, List<String> variants) {
        Set<String> queries = new LinkedHashSet<>();
        queries.add(question);
        queries.addAll(variants);
        return List.copyOf(queries);
    }

    /** 防止补充问题把原问题中的一个标准角色替换成另一个角色。 */
    private boolean violatesRoleSubject(String question, String rewrittenQuestion) {
        if (question.contains("系统用户") && !rewrittenQuestion.contains("系统用户")) return true;
        if (question.contains("销售人员") && !rewrittenQuestion.contains("销售人员")) return true;
        if (question.contains("采购管理员") && !rewrittenQuestion.contains("采购管理员")) return true;
        if (question.contains("普通用户")
                && (rewrittenQuestion.contains("销售人员") || rewrittenQuestion.contains("采购管理员"))) {
            return true;
        }
        return false;
    }

    /** 多路查询整理结果；澄清字段暂保留兼容，当前固定为空。 */
    public record MultiQueryResult(List<String> queries, String clarification) { }
}
