package ru.teacherstaff.adaptive;

import org.springframework.jdbc.core.JdbcTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * «Контрольная точка» of an attestation (owner, 2026-12-21: students who know nothing sat the whole 45 minutes waiting for a
 * chance to copy). The attestation task's first step has its own check (tasks.first_step_source, the bank's firstStep: the
 * student's code with that harness, a green run = the step is done; the output is not compared). It must pass within
 * MINUTES of the start: each «Запустить» checks it while pending, and at the deadline the last autosaved code is checked
 * once more (BoardTests.settle). Still not passed — the attestation ends (checkpoint_status FAILED) and is checked and
 * graded as usual; the teacher calls the student again for a re-take with another story. A task without firstStep has no
 * checkpoint. Piston down at the deadline — UNAVAILABLE, the attestation goes on.
 * <p>STALL: the teacher's screen marks a running attestation whose code has not changed this long (progress_at), next to
 * «Завершить». Only the time of the last change is kept — never what the student did meanwhile.
 */
final class AttestationCheckpoint {
    static final Duration MINUTES = Duration.ofMinutes(10), STALL = Duration.ofMinutes(5);
    static final String PASSED = "PASSED", FAILED = "FAILED", UNAVAILABLE = "UNAVAILABLE";
    private final JdbcTemplate db;
    private final PistonCodeRunner runner;

    AttestationCheckpoint(JdbcTemplate db, PistonCodeRunner runner) {
        this.db = db;
        this.runner = runner;
    }

    /**
     * The deadline of an attestation started (or its task replaced) at `at` with this task: null without a first-step check
     * or when the attestation ends before it anyway.
     */
    Instant deadline(Object taskId, Instant at, Instant endsAt) {
        if (!(taskId instanceof Number id) || firstStep(id.longValue()) == null) return null;
        Instant deadline = at.plus(MINUTES);
        return deadline.isBefore(endsAt) ? deadline : null;
    }

    String firstStep(long taskId) {
        var rows = db.queryForList("select first_step_source from tasks where id=?", String.class, taskId);
        return rows.isEmpty() || rows.getFirst() == null || rows.getFirst().isBlank() ? null : rows.getFirst();
    }

    /**
     * The first step of the code: PASSED, FAILED (with the check's message) or UNAVAILABLE.
     */
    Result check(Language lang, long taskId, String code) {
        String source = firstStep(taskId);
        if (source == null) return new Result(PASSED, null);
        if (code == null || code.isBlank()) return new Result(FAILED, "Код не написан");
        if (!runner.status(lang).available()) return new Result(UNAVAILABLE, null);
        var run = runner.run(lang, code, source);
        if (run.outcome() == PistonCodeRunner.Outcome.UNAVAILABLE) return new Result(UNAVAILABLE, null);
        return run.passed() ? new Result(PASSED, null) : new Result(FAILED, run.output());
    }

    /**
     * The checkpoint as the student and the teacher see it: {at, status}; null without one.
     */
    static Map<String, Object> view(Map<String, Object> t) {
        if (t.get("checkpoint_at") == null) return null;
        var view = new LinkedHashMap<String, Object>();
        view.put("at", t.get("checkpoint_at"));
        view.put("status", t.get("checkpoint_status"));
        view.put("minutes", MINUTES.toMinutes());
        return view;
    }

    record Result(String status, String message) {
        boolean passed() {
            return PASSED.equals(status);
        }
    }
}
