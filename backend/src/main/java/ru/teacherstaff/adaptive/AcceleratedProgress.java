package ru.teacherstaff.adaptive;

import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;

/** Stable assignment of accepted tasks to the iteration in which they were earned. */
final class AcceleratedProgress {
    private final JdbcTemplate db;
    AcceleratedProgress(JdbcTemplate db) { this.db = db; }

    boolean enabled(long user, String language) {
        return db.queryForObject("select exists(select 1 from student_languages where user_id=? and language=? and accelerated_mode=1)", Integer.class, user, language) == 1;
    }

    boolean initialized(long user, String skill) {
        return db.queryForObject("select exists(select 1 from student_languages x join skills s on s.language=x.language where x.user_id=? and s.code=? and x.iteration_ledger_initialized=1)", Integer.class, user, skill) == 1;
    }

    void initialize(long user, Language lang) {
        var events = db.queryForList("""
                select ts.skill_code, l.id lesson_id, coalesce(l.language_lesson_number,l.lesson_number) number,
                       s.task_id, min(s.id) submission_id
                from lessons l
                join submissions s on s.lesson_id=l.id and s.passed=1 and s.revoked_at is null
                join successful_task_credit c on c.user_id=l.user_id and c.task_id=s.task_id
                join task_target_skills ts on ts.task_id=s.task_id
                join skills k on k.code=ts.skill_code and k.language=?
                where l.user_id=?
                  and not exists(select 1 from lesson_tasks lt where lt.lesson_id=l.id and lt.task_id=s.task_id and lt.retake_id is not null)
                  and s.id>coalesce((select max(o.last_submission_id) from topic_reopens o where o.user_id=l.user_id and o.skill_code=ts.skill_code),0)
                group by ts.skill_code,l.id,s.task_id
                order by ts.skill_code,number,l.id,submission_id
                """, lang.name(), user);
        String skill = null;
        var state = IterationRule.Topic.NEW;
        Set<Long> seen = new HashSet<>(), iterated = new HashSet<>();
        for (var event : events) {
            String eventSkill = (String) event.get("skill_code");
            if (!eventSkill.equals(skill)) {
                skill = eventSkill;
                state = IterationRule.Topic.NEW;
                seen.clear();
                iterated.clear();
            }
            long task = ((Number) event.get("task_id")).longValue();
            long lesson = ((Number) event.get("lesson_id")).longValue();
            if (!seen.add(task)) continue;
            var after = IterationRule.credit(state, ((Number) event.get("number")).intValue(), iterated.contains(lesson));
            if (!after.equals(state)) {
                db.update("insert or ignore into skill_iteration_credits(user_id,skill_code,task_id,lesson_id,iteration_number,submission_id) values(?,?,?,?,?,?)",
                        user, skill, task, lesson, state.completed() + 1, event.get("submission_id"));
                if (after.completed() > state.completed()) iterated.add(lesson);
            }
            state = after;
        }
        db.update("update student_languages set iteration_ledger_initialized=1 where user_id=? and language=?", user, lang.name());
    }

    void credit(long user, String skill, long lesson, int number, long task, long submission) {
        var row = db.queryForMap("""
                select completed_iterations,first_iteration_lesson_number,mastered
                from student_skills where user_id=? and skill_code=?
                """, user, skill);
        int completed = ((Number) row.get("completed_iterations")).intValue();
        if (((Number) row.get("mastered")).intValue() != 0) return;
        Integer first = row.get("first_iteration_lesson_number") == null ? null
                : ((Number) row.get("first_iteration_lesson_number")).intValue();
        if (!IterationRule.due(new IterationRule.Topic(completed, 0, first), number)) return;
        if (db.queryForObject("select exists(select 1 from skill_iterations where user_id=? and skill_code=? and lesson_id=?)",
                Integer.class, user, skill, lesson) == 1) return;
        db.update("insert or ignore into skill_iteration_credits(user_id,skill_code,task_id,lesson_id,iteration_number,submission_id) values(?,?,?,?,?,?)",
                user, skill, task, lesson, completed + 1, submission);
        project(user, skill, true);
    }

    void project(long user, String skill, boolean preserveMastery) {
        var rows = db.queryForList("""
                select c.iteration_number,c.lesson_id,coalesce(l.language_lesson_number,l.lesson_number) number
                from skill_iteration_credits c
                join lessons l on l.id=c.lesson_id
                join successful_task_credit x on x.user_id=c.user_id and x.task_id=c.task_id
                where c.user_id=? and c.skill_code=? order by c.submission_id
                """, user, skill);
        var byIteration = new ArrayList<List<Map<String, Object>>>();
        for (int i = 0; i < 3; i++) byIteration.add(new ArrayList<>());
        for (var row : rows) {
            int iteration = ((Number) row.get("iteration_number")).intValue();
            if (iteration >= 1 && iteration <= 3) byIteration.get(iteration - 1).add(row);
        }
        String language = db.queryForObject("select language from skills where code=?", String.class, skill);
        boolean fast = enabled(user, language);
        var old = db.queryForList("""
                select completed_iterations,iteration_successes,first_iteration_lesson_number,mastered
                from student_skills where user_id=? and skill_code=?
                """, user, skill);
        boolean wasMastered = !old.isEmpty() && ((Number) old.getFirst().get("mastered")).intValue() != 0;
        boolean mastered = preserveMastery && wasMastered;
        int completed = 0, successes = 0;
        Integer first = null;
        var completions = new ArrayList<Map<String, Object>>();
        for (int i = 0; i < (fast ? 2 : 3); i++) {
            var items = byIteration.get(i);
            int threshold = fast ? 1 : ApiController.ITERATION_TASKS[i];
            if (items.size() < threshold) {
                successes = items.size();
                break;
            }
            var event = items.get(threshold - 1);
            completions.add(event);
            completed++;
            if (first == null) first = ((Number) event.get("number")).intValue();
        }
        if (completed == (fast ? 2 : 3)) mastered = true;
        if (mastered && preserveMastery && wasMastered) {
            // A mastered topic never reopens merely because the mode changed.
            var previous = old.getFirst();
            completed = ((Number) previous.get("completed_iterations")).intValue();
            successes = ((Number) previous.get("iteration_successes")).intValue();
            first = previous.get("first_iteration_lesson_number") == null ? null
                    : ((Number) previous.get("first_iteration_lesson_number")).intValue();
        } else {
            db.update("delete from skill_iterations where user_id=? and skill_code=?", user, skill);
            for (int i = 0; i < completions.size(); i++)
                db.update("insert or ignore into skill_iterations(user_id,skill_code,iteration_number,lesson_id) values(?,?,?,?)",
                        user, skill, i + 1, completions.get(i).get("lesson_id"));
        }
        db.update("""
                insert into student_skills(user_id,skill_code,completed_iterations,iteration_successes,first_iteration_lesson_number,mastered)
                values(?,?,?,?,?,?) on conflict(user_id,skill_code) do update set
                completed_iterations=excluded.completed_iterations,iteration_successes=excluded.iteration_successes,
                first_iteration_lesson_number=excluded.first_iteration_lesson_number,mastered=excluded.mastered
                """, user, skill, completed, successes, first, mastered ? 1 : 0);
    }
}
