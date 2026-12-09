package ru.teacherstaff.adaptive;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The teacher's lesson view: each task of a lesson with the assistant messages about it. A message knows its task
 * (chat_messages.task_id, since V54); an older one goes to the first task, in lesson order, not yet solved or taken off the
 * lesson when it was written — before V54 the assistant answered only about the current unsolved task. A message after
 * every task closed stays with the lesson only.
 */
final class LessonChatPlacement {
    private LessonChatPlacement() {
    }

    /**
     * tasks in lesson order, each with "id", "replacedAt" and its "submissions" (passed, createdAt); adds "chat" to every task.
     */
    static void place(List<Map<String, Object>> tasks, List<Map<String, Object>> chat) {
        for (var t : tasks) t.put("chat", new ArrayList<Map<String, Object>>());
        for (var m : chat) {
            var task = m.get("taskId") instanceof Number id ? byId(tasks, id.longValue()) : byTime(tasks, time(m.get("createdAt")));
            if (task != null) chatOf(task).add(m);
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> chatOf(Map<String, Object> task) {
        return (List<Map<String, Object>>) task.get("chat");
    }

    private static Map<String, Object> byId(List<Map<String, Object>> tasks, long id) {
        for (var t : tasks) if (t.get("id") instanceof Number n && n.longValue() == id) return t;
        return null;
    }

    private static Map<String, Object> byTime(List<Map<String, Object>> tasks, String at) {
        if (at == null) return null;
        for (var t : tasks) {
            String closed = closedAt(t);
            if (closed == null || at.compareTo(closed) <= 0) return t;
        }
        return null;
    }

    /** The first accepted submission or the moment the task was taken off the lesson, whichever came first; null — still open. */
    @SuppressWarnings("unchecked")
    private static String closedAt(Map<String, Object> task) {
        String closed = time(task.get("replacedAt"));
        if (task.get("submissions") instanceof List<?> submissions)
            for (var s : (List<Map<String, Object>>) submissions)
                if (truthy(s.get("passed"))) {
                    String at = time(s.get("createdAt"));
                    if (at != null && (closed == null || at.compareTo(closed) < 0)) closed = at;
                    break;
                }
        return closed;
    }

    private static boolean truthy(Object value) {
        return value instanceof Boolean b ? b : value instanceof Number n && n.intValue() != 0;
    }

    /** SQLite CURRENT_TIMESTAMP ("2026-12-08 12:00:00") and Instant ("2026-12-08T12:00:00.123Z") as one comparable form. */
    static String time(Object value) {
        if (!(value instanceof String s) || s.length() < 19) return null;
        return s.substring(0, 19).replace('T', ' ');
    }
}
