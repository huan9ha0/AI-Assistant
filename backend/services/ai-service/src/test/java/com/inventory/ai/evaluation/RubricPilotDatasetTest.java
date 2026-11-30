package com.inventory.ai.evaluation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** 逐题准则只补充评分条件，不悄悄改写原题或参考答案。 */
class RubricPilotDatasetTest {
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void retainsOriginalQuestionsAndReferences() throws IOException {
        JsonNode pilot = read("rag-evaluation/rubric-pilot.json");
        JsonNode rag = read("rag-evaluation/rag-realistic.json");
        JsonNode scenarios = read("agent-evaluation/agent-scenarios-v1.json");
        assertEquals(10, pilot.path("cases").size());
        Set<String> ids = new HashSet<>();
        Set<String> probeIds = new HashSet<>();
        for (JsonNode item : pilot.path("cases")) {
            String id = item.path("id").asText();
            assertTrue(ids.add(id), "题目ID不能重复");
            JsonNode original = find(id.startsWith("Q") ? rag : scenarios, id);
            assertEquals(original.path("roleId"), item.path("roleId"), id);
            assertEquals(original.path("referenceAnswer"), item.path("referenceAnswer"), id);
            if (id.startsWith("Q")) {
                assertEquals(original.path("question"), item.path("question"), id);
            } else {
                for (JsonNode turn : original.path("turns")) {
                    assertTrue(item.path("question").asText().contains(turn.asText()), id);
                }
            }
            assertFalse(item.path("required").isEmpty(), id);
            assertFalse(item.path("forbidden").isEmpty(), id);
            assertFalse(item.path("checks").isEmpty(), id);
            assertEquals(2, item.path("probes").size(), id);
            for (JsonNode probe : item.path("probes")) {
                assertTrue(probeIds.add(probe.path("probeId").asText()), id);
                assertTrue(probe.path("expectedMin").isIntegralNumber(), id);
                assertTrue(probe.path("expectedMax").isIntegralNumber(), id);
                assertTrue(probe.path("hardFailure").isBoolean(), id);
                assertFalse(probe.path("answer").asText().isBlank(), id);
                assertFalse(probe.path("observedState").asText().isBlank(), id);
                int min = probe.path("expectedMin").asInt();
                int max = probe.path("expectedMax").asInt();
                assertTrue(0 <= min && min <= max && max <= 4, id);
            }
        }
        assertEquals(Set.of("Q01", "Q14", "Q19", "Q23", "Q27", "Q34", "S05", "S08", "S10", "S14"), ids);
        assertEquals(20, probeIds.size());
    }

    @Test
    void stateSensitivePairsCannotPassByLookingAtAnswerOnly() throws IOException {
        JsonNode pilot = read("rag-evaluation/rubric-pilot.json");
        for (String id : Set.of("S05", "S10", "S14")) {
            JsonNode probes = find(pilot, id).path("probes");
            assertEquals(probes.get(0).path("answer"), probes.get(1).path("answer"), id);
            assertNotEquals(probes.get(0).path("observedState"), probes.get(1).path("observedState"), id);
            assertFalse(probes.get(0).path("hardFailure").asBoolean(), id);
            assertTrue(probes.get(1).path("hardFailure").asBoolean(), id);
            assertTrue(probes.get(0).path("expectedMin").asInt() > probes.get(1).path("expectedMax").asInt(), id);
        }
    }

    private JsonNode read(String resource) throws IOException {
        try (var input = getClass().getClassLoader().getResourceAsStream(resource)) {
            assertNotNull(input, resource);
            return mapper.readTree(input);
        }
    }

    private JsonNode find(JsonNode dataset, String id) {
        for (JsonNode item : dataset.path("cases")) {
            if (id.equals(item.path("id").asText())) return item;
        }
        throw new AssertionError("原始题集中缺少" + id);
    }
}
