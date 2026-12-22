package ru.teacherstaff.adaptive;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.*;

/**
 * The lesson's task list beside the task («Урок»): every task given in the open lesson in lesson order, with its topic and
 * whether it is solved. Only what the student has already seen: tasks to come are not named. Titles come from the translation
 * cache, so the list never waits for the LLM.
 */
final class LessonOutline {
    private LessonOutline() {
    }

    static List<Map<String, Object>> tasks(JdbcTemplate db, ContentTranslations translations, long lessonId) {
        var result = new ArrayList<Map<String, Object>>();
        for (var row : db.queryForList("select t.id,t.title,lt.retake_id,(select k.title from task_target_skills ts join skills k on k.code=ts.skill_code where ts.task_id=t.id limit 1) as skill_title,"
                                       + "exists(select 1 from submissions s where s.lesson_id=lt.lesson_id and s.task_id=lt.task_id and s.passed=1 and s.revoked_at is null) as passed "
                                       + "from lesson_tasks lt join tasks t on t.id=lt.task_id where lt.lesson_id=? and lt.replaced_at is null order by lt.rowid", lessonId)) {
            var task = new LinkedHashMap<String, Object>();
            task.put("id", row.get("id"));
            task.put("title", translations.cachedText((String) row.get("title"), "task-title"));
            task.put("skillTitle", row.get("skill_title") == null ? null : translations.cachedText((String) row.get("skill_title"), "skill-title"));
            task.put("passed", ((Number) row.get("passed")).intValue() == 1);
            task.put("extra", row.get("retake_id") != null);
            result.add(task);
        }
        return result;
    }
}
