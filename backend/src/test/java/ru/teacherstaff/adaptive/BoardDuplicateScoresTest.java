package ru.teacherstaff.adaptive;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class BoardDuplicateScoresTest {
    @Test
    void duplicateKindsAreScoredIndependentlyAndLegacyKeysStillWork() {
        var results = List.<Map<String, Object>>of(
                Map.of("kind", "code", "itemKey", "code_1", "passed", true),
                Map.of("kind", "code", "itemKey", "code_2", "passed", false),
                Map.of("kind", "fix", "passed", false));
        var assessment = Map.of("status", "DONE", "items", List.of(
                Map.of("item", "code_2", "verdict", "частично верно"),
                Map.of("item", "fix", "verdict", "верно")));
        assertEquals(Map.of("code_1", 1.0, "code_2", 0.5, "fix", 1.0), BoardTests.scores(results, assessment));
        assertEquals(4, BoardTests.grade(results, assessment));
        var items = List.<Map<String, Object>>of(
                Map.of("kind", "code", "itemKey", "code_1", "zone", "minimum"),
                Map.of("kind", "code", "itemKey", "code_2", "zone", "minimum"),
                Map.of("kind", "fix", "zone", "above"));
        assertEquals(false, BoardTests.floor(items, BoardTests.scores(results, assessment)));
    }
}
