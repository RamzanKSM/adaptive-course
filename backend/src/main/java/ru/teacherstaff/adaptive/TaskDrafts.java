package ru.teacherstaff.adaptive;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.time.Clock;
import java.util.Map;

/**
 * Server drafts of lesson tasks: the code being typed is saved here (besides the browser's copy) so it follows the student
 * to another computer. A draft is saved only for a task given to the student in one of their lessons and is dropped
 * when the task is solved. The practice attestation has its own drafts (AttestationPractice).
 */
@RestController
@RequestMapping("/api")
class TaskDrafts {
    private final JdbcTemplate db;
    private final Clock clock;

    TaskDrafts(JdbcTemplate db, Clock clock) {
        this.db = db;
        this.clock = clock;
    }

    @SuppressWarnings("unchecked")
    private static long student(HttpServletRequest r) {
        var u = (Map<String, Object>) r.getAttribute("user");
        if (u == null || !"STUDENT".equals(u.get("role"))) throw new ApiError("FORBIDDEN", "Доступно только студенту");
        return ((Number) u.get("id")).longValue();
    }

    @PutMapping("/tasks/{taskId}/draft")
    Map<String, Object> save(@PathVariable long taskId, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest r) {
        long user = student(r);
        if (body == null || !(body.get("code") instanceof String code) || code.length() > ApiController.SOURCE_LIMIT)
            throw new ApiError("INVALID_SOURCE", "Код должен быть строкой не длиннее " + ApiController.SOURCE_LIMIT + " символов");
        String now = clock.instant().toString();
        int changed = db.update("insert into task_drafts(user_id,task_id,code,updated_at) "
                + "select ?,?,?,? where exists(select 1 from lesson_tasks lt join lessons l on l.id=lt.lesson_id where l.user_id=? and lt.task_id=?) "
                + "on conflict(user_id,task_id) do update set code=excluded.code,updated_at=excluded.updated_at", user, taskId, code, now, user, taskId);
        if (changed == 0) throw new NotFoundError("TASK_NOT_FOUND", "Задача не найдена в твоих уроках");
        return draft(db, user, taskId);
    }

    static Map<String, Object> draft(JdbcTemplate db, long user, Object taskId) {
        var rows = db.queryForList("select code,updated_at as updatedAt from task_drafts where user_id=? and task_id=?", user, taskId);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    static void solved(JdbcTemplate db, long user, Object taskId) {
        db.update("delete from task_drafts where user_id=? and task_id=?", user, taskId);
    }
}
