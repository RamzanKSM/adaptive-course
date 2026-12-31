package ru.teacherstaff.adaptive;

import org.springframework.jdbc.core.JdbcTemplate;

/**
 * What a student is told about one check, beyond the runner's verdict.
 * <p>A program that crashes or does not compile cannot be judged by its approach: the structure check («Неверный подход»)
 * would send the student to fix the wrong thing, so the console's error wins. A crash for want of input (EOFError,
 * NoSuchElementException) is the console's own stdin, not the program's fault, and leaves the verdict alone.
 * <p>The attempt number counts the student's submissions of the task on the server, after the last revoked one (a revoked
 * solution starts the task over), so «решено с первой попытки» stays true after a reload or on another computer.
 */
final class CheckFeedback {
    private CheckFeedback() {
    }

    static PistonCodeRunner.Run crashFirst(PistonCodeRunner.Run result, Language lang, PistonCodeRunner.Console console) {
        if (result == null || result.passed() || console == null || result.output() == null || !result.output().startsWith("Неверный подход"))
            return result;
        String error = console.error() == null ? "" : console.error().strip();
        if (error.isEmpty() || error.contains("EOFError") || error.contains("NoSuchElementException")) return result;
        return switch (console.status()) {
            case "COMPILE_ERROR" -> new PistonCodeRunner.Run(false, (lang == Language.JAVA ? "Ошибка компиляции Java:\n" : "Синтаксическая ошибка в коде Python:\n") + error);
            case "RUNTIME_ERROR" -> new PistonCodeRunner.Run(false, "Ошибка выполнения:\n" + error);
            default -> result;
        };
    }

    static int attempts(JdbcTemplate db, long user, Object task) {
        Integer n = db.queryForObject("""
                select count(*) from submissions s join lessons l on l.id=s.lesson_id
                where l.user_id=? and s.task_id=? and s.id > coalesce((select max(x.id) from submissions x join lessons y on y.id=x.lesson_id
                                                                        where y.user_id=? and x.task_id=? and x.revoked_at is not null), 0)""",
                Integer.class, user, task, user, task);
        return n == null ? 0 : n;
    }
}
