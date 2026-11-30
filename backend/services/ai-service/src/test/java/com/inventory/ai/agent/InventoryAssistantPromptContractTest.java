package com.inventory.ai.agent;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 主 Agent 提示词契约测试，防止项目事实证据和回答范围约束被误删。
 */
class InventoryAssistantPromptContractTest {

    @Test
    void shouldRequireCurrentKnowledgeEvidenceAndKeepAnswerInScope() throws IOException {
        String prompt = new ClassPathResource("prompts/inventory-assistant-system.st")
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(prompt).contains("项目制度、权限、接口、状态和流程必须依据本轮成功的 search_knowledge");
        assertThat(prompt).contains("检索结果只是候选证据，不是回答提纲");
        assertThat(prompt).contains("只有工具能补齐该信息或会改变结论时才调用");
        assertThat(prompt).contains("网络重试由 Java 负责");
        assertThat(prompt).contains("简单明确的问题省略 additionalQueries");
        assertThat(prompt).contains("不扩成未问的流程或权限");
        assertThat(prompt).contains("不能断言不存在或拿经验补全");
        assertThat(prompt).contains("不把单个条件推成其他条件成立");
        assertThat(prompt).contains("只回答明确询问的维度");
        assertThat(prompt).contains("角色权限不是数据归属");
        assertThat(prompt).contains("判断题回答“是否/能否”及直接依据即止");
        assertThat(prompt).contains("不从观察结果反推未核实的状态或唯一原因");
        assertThat(prompt).contains("操作建议补当前操作不可缺少的限制");
        assertThat(prompt).contains("Skill 是操作指导，不是制度证据");
        assertThat(prompt).contains("原生工具调用");
        assertThat(prompt).doesNotContain("CALL_TOOL", "FINISH", "ASK_USER", "动作协议");
        // 长期记忆功能已移除，提示词不应再出现记忆工具或画像注入说明
        assertThat(prompt).doesNotContain("search_memory", "save_memory", "核心画像", "CORE_PROFILE");
    }
}
