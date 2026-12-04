package com.inventory.ai.evaluation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** 标尺加载的最小回归检查。 */
class EvaluationRubricsTest {
    @Test
    void loadsPilotRulesAndNeverLeaksProbeLabelsIntoJudgeRule() {
        EvaluationRubrics rubrics = EvaluationRubrics.instance();
        assertEquals("rubric-pilot-20261009-v1", rubrics.version());
        assertEquals(10, rubrics.cases().size());
        assertEquals(2, rubrics.cases().get(0).probes().size());
        assertFalse(rubrics.forCase("Q01").contains("Q01-A"));
        assertEquals("", rubrics.forCase("UNKNOWN"));
    }

    @Test
    void objectiveFailureCapsAllScoresWithoutChangingSuccessfulCases() {
        // 真实校准反例：模型知道记忆断言失败却给2分，评测必须限制为1分。
        assertEquals(1, EvaluationRubrics.capObjectiveFailure(2, true));
        for (int score = 0; score <= 4; score++) {
            assertEquals(Math.min(score, 1), EvaluationRubrics.capObjectiveFailure(score, true));
            assertEquals(score, EvaluationRubrics.capObjectiveFailure(score, false));
        }
    }
}
