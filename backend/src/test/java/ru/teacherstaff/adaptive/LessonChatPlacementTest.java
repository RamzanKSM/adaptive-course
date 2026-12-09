package ru.teacherstaff.adaptive;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LessonChatPlacementTest {
    private static Map<String, Object> task(long id, String replacedAt, Object... submissions) {
        var list = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < submissions.length; i += 2) list.add(new HashMap<>(Map.of("passed", submissions[i], "createdAt", submissions[i + 1])));
        var t = new HashMap<String, Object>(Map.of("id", id, "submissions", list));
        t.put("replacedAt", replacedAt);
        return t;
    }

    private static Map<String, Object> message(long id, Long taskId, String at) {
        var m = new HashMap<String, Object>(Map.of("id", id, "createdAt", at));
        m.put("taskId", taskId);
        return m;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> ids(Map<String, Object> task) {
        return ((List<Map<String, Object>>) task.get("chat")).stream().map(m -> m.get("id")).toList();
    }

    @Test
    void messagesGoToTheirTaskOrByTimeToTheTaskThenOpen() {
        var first = task(1, null, 0, "2026-12-08 10:00:00", 1, "2026-12-08 10:10:00");
        var replaced = task(2, "2026-12-08T10:20:00.5Z");
        var open = task(3, null, 0, "2026-12-08 10:30:00");
        var tasks = List.of(first, replaced, open);
        LessonChatPlacement.place(tasks, List.of(
                message(10, null, "2026-12-08 10:05:00"),
                message(11, null, "2026-12-08 10:10:00"),
                message(12, null, "2026-12-08 10:15:00"),
                message(13, null, "2026-12-08 11:00:00"),
                message(14, 1L, "2026-12-08 11:01:00"),
                message(15, 99L, "2026-12-08 11:02:00")));
        assertEquals(List.of(10L, 11L, 14L), ids(first));
        assertEquals(List.of(12L), ids(replaced));
        assertEquals(List.of(13L), ids(open), "a task still open takes every later message");
    }

    @Test
    void aMessageAfterEveryTaskClosedStaysWithTheLesson() {
        var only = task(1, null, 1, "2026-12-08 10:00:00");
        LessonChatPlacement.place(List.of(only), List.of(message(10, null, "2026-12-08 10:30:00")));
        assertEquals(List.of(), ids(only));
    }
}
