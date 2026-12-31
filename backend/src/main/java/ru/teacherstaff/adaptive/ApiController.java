package ru.teacherstaff.adaptive;

import jakarta.servlet.http.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.concurrent.ConcurrentHashMap;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api")
public class ApiController {
    /**
     * Verification is strict (reference must pass, wrong solutions must fail), so the generator gets three tries.
     */
    static final int GENERATION_ATTEMPTS = 3;
    static final long VARIANT_PRIME = 2_147_483_647L;
    static final int SOURCE_LIMIT = 64_000;
    static final int LOGIN_MAX = 64, NAME_MAX = 100, GROUP_MAX = 60;
    /**
     * Tasks in an iteration: the first one learns the topic (3), the repetitions recall it (2, then 1). Mastery: 6 tasks.
     */
    static final int[] ITERATION_TASKS = {3, 2, 1};
    /**
     * Difficulty steps of each iteration: 1→2→3 at first, then 2→3, then a single step-3 task.
     */
    static final int[][] ITERATION_STEPS = {{1, 2, 3}, {2, 3}, {3}};
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(ApiController.class);
    private static final List<String> INTERNAL_TERMS = List.of("solution.py", "test_solution", "run_checks", "TestHarness", "harness", "PASS_MARKER", "Piston");
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    /**
     * Topics that still need practice: not mastered and not confirmed by the diagnostic, in course order. The diagnostic
     * decides per topic, so a strong block no longer hides a weak topic inside it, and a fully confirmed course has nothing to start.
     */
    private static final String NEEDS_PRACTICE = "coalesce(x.mastered,0)=0 and not exists(select 1 from diagnostic_skill_results d where d.user_id=x2.uid and d.skill_code=s.code and d.confirmed=1)";
    private final JdbcTemplate db;
    private final AcceleratedProgress accelerated;
    private final ContentTranslations translations;
    private final PistonCodeRunner codeRunner;
    private final LlmTutor tutor;
    private final LearningContentGenerator contentGenerator;
    private final TaskVerifier verifier;
    private final DiagnosticProfile diagnostics;
    private final TransactionTemplate tx;
    private final LlmSettings llmSettings;
    private final ProgressAnalytics analytics;
    private final PairWork pairWork;
    private final BoardTests boardTests;
    private final BoardStations boardStations;
    private final FortuneWheel wheel;
    /**
     * Serializes /learning/next per student and course. It replaces what the long transaction never really gave:
     * a second request for the same lesson (double click, React StrictMode) waits and then sees the task the first one
     * assigned, instead of generating and assigning another. Other students are not affected.
     */
    private final TopicRetakes retakes;
    private final AttestationPractice practices;
    private final IntegrativeTasks integratives;
    private final ConcurrentHashMap<String, java.util.concurrent.locks.ReentrantLock> lessonLocks = new ConcurrentHashMap<>();
    private final BCryptPasswordEncoder passwords = new BCryptPasswordEncoder();
    /**
     * Students' courses whose /learning/next is preparing content right now: such a lesson is never closed as idle.
     */
    private final Set<String> preparing = ConcurrentHashMap.newKeySet();
    private final RunLimiter runLimiter = new RunLimiter(30, 60_000);
    /**
     * Console runs of submissions: platform threads (see BackgroundThreads), created on demand and reused while busy.
     */
    private final java.util.concurrent.ExecutorService consoleRuns = java.util.concurrent.Executors.newCachedThreadPool(BackgroundThreads.named("console-run-", 0));
    private final java.util.Random random = new java.security.SecureRandom();
    @Value("${app.session-hours}")
    long sessionHours;
    @Value("${app.lesson.idle-minutes:20}")
    int idleMinutes;
    @Value("${app.cookie-secure}")
    boolean secureCookie;
    @Value("${app.piston.base-url}")
    String pistonUrl;
    /** Yandex Metrika counter with Webvisor: only students load it; empty or not a number — nothing is loaded. */
    @Value("${app.metrika.counter:}")
    String metrikaCounter;

    ApiController(JdbcTemplate db, PistonCodeRunner codeRunner, LlmTutor tutor, LearningContentGenerator contentGenerator, TaskVerifier verifier, DiagnosticProfile diagnostics, TransactionTemplate tx, LlmSettings llmSettings, ProgressAnalytics analytics, PairWork pairWork, BoardTests boardTests, BoardStations boardStations, FortuneWheel wheel, TopicRetakes retakes, AttestationPractice practices, IntegrativeTasks integratives) {
        this.db = db;
        this.accelerated = new AcceleratedProgress(db);
        this.translations = new ContentTranslations(db, tutor);
        this.codeRunner = codeRunner;
        this.tutor = tutor;
        this.contentGenerator = contentGenerator;
        this.verifier = verifier;
        this.diagnostics = diagnostics;
        this.tx = tx;
        this.llmSettings = llmSettings;
        this.analytics = analytics;
        this.pairWork = pairWork;
        this.boardTests = boardTests;
        this.boardStations = boardStations;
        this.wheel = wheel;
        this.retakes = retakes;
        this.practices = practices;
        this.integratives = integratives;
    }

    private static Instant lastActivity(Object lastActivityAt, Object startedAt) {
        for (Object value : new Object[]{lastActivityAt, startedAt}) {
            if (value == null) continue;
            String text = value.toString().trim();
            try {
                return text.contains("T") ? Instant.parse(text) : java.time.LocalDateTime.parse(text.replace(' ', 'T')).toInstant(java.time.ZoneOffset.UTC);
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /**
     * The variants of one story in an order of the student's own: an affine permutation of task ids modulo a prime, seeded
     * by the student id. Classmates sitting side by side get different first variants; one student always the same.
     */
    static long[] variantOrder(long userId) {
        var random = new SplittableRandom(userId);
        return new long[]{1 + random.nextLong(VARIANT_PRIME - 1), random.nextLong(VARIANT_PRIME)};
    }

    private static boolean storySolved(Map<String, Object> task) {
        return task.get("story_solved") instanceof Number n && n.intValue() != 0;
    }

    /**
     * The best candidate has the requested difficulty and belongs to a story the student has not solved.
     */
    private static boolean hasDifficulty(List<Map<String, Object>> tasks, int difficulty) {
        return !tasks.isEmpty() && !storySolved(tasks.getFirst()) && tasks.getFirst().get("difficulty") instanceof Number d && d.intValue() == difficulty;
    }

    private static String abbreviate(String value, int max) {
        String flat = value.replaceAll("\\s+", " ").strip();
        return flat.length() <= max ? flat : flat.substring(0, max) + "…";
    }

    /**
     * Students must not see how checking works; the prompt forbids it and this catches what slips through.
     */
    static String internalTerm(String statement) {
        String lower = statement.toLowerCase(Locale.ROOT);
        for (String term : INTERNAL_TERMS) if (lower.contains(term.toLowerCase(Locale.ROOT))) return term;
        return null;
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static InvalidGeneratedContentException rejected(String reason) {
        return new InvalidGeneratedContentException(reason);
    }

    /**
     * Java harnesses print the pass marker themselves; Python checks expose run_checks() and the fixed entry point prints it.
     */
    static boolean validHarness(Language lang, String testSource) {
        return lang == Language.PYTHON
                ? testSource.contains("def run_checks(") && testSource.contains("solution")
                : testSource.contains("class TestHarness") && testSource.contains("main(") && testSource.contains(PistonCodeRunner.PASS_MARKER_PLACEHOLDER);
    }

    private static long ms(long nanos) {
        return nanos / 1_000_000;
    }

    /**
     * A wrong output in a task without hidden cases: the expected output is the statement's example, so the student
     * sees both side by side. Null when it does not apply (passed, hidden cases, a crash, unknown expected output).
     */
    private static Map<String, Object> outputMismatch(PistonCodeRunner.Run result, TaskGoal goal, boolean noCases, PistonCodeRunner.Console console) {
        if (result.passed() || !noCases || goal == null || goal.expectedOutput() == null || console == null || !"OK".equals(console.status()) || console.truncated())
            return null;
        if (goal.kind() != TaskGoal.Kind.OUTPUT_TEXT && goal.kind() != TaskGoal.Kind.FIXED_ARITHMETIC) return null;
        String actual = console.stdout() == null ? "" : console.stdout();
        return actual.equals(goal.expectedOutput()) ? null : Map.of("expected", goal.expectedOutput(), "actual", actual);
    }

    private static Object jsonValue(String text) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue(text, Map.class);
        } catch (Exception e) {
            return null;
        }
    }

    private static String jsonText(Object value) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * session_participant as the boolean the API speaks.
     */
    private static Map<String, Object> participantFlag(Map<String, Object> student) {
        student.put("sessionParticipant", ((Number) student.get("sessionParticipant")).intValue() == 1);
        return student;
    }

    /**
     * The board test's browser token (X-Board-Device), see BoardTests.deviceHash; a station's token is not accepted from a browser.
     */
    private static String boardDevice(HttpServletRequest r) {
        String d = r.getHeader("X-Board-Device");
        return d == null || d.length() > 200 || d.strip().startsWith("station:") ? null : d;
    }

    private static long station(HttpServletRequest r) {
        return ((Number) ((Map<?, ?>) r.getAttribute("station")).get("id")).longValue();
    }

    /**
     * Levels of a model as the App Server reports them; the safe fallback when it does not.
     */
    private static List<String> effortsOf(List<ModelOption> models, String id) {
        return models.stream().filter(m -> m.id().equals(id)).findFirst().map(ModelOption::efforts).filter(e -> !e.isEmpty()).orElse(LlmSettings.FALLBACK_EFFORTS);
    }

    /**
     * gpt-5.6-terra → GPT-5.6-Terra, the way the App Server names its models.
     */
    static String prettyModelName(String id) {
        var parts = new ArrayList<String>();
        for (String part : id.split("-"))
            parts.add(part.equalsIgnoreCase("gpt") ? "GPT" : part.isEmpty() ? part : Character.toUpperCase(part.charAt(0)) + part.substring(1));
        return String.join("-", parts);
    }

    private static String rateLimitMessage(LlmSettings.ChatQuota q) {
        if (q.dayLimit() > 0 && q.dayUsed() >= q.dayLimit()) {
            long minutes = Math.max(1, (q.retryAfterSeconds() + 59) / 60);
            String wait = minutes < 60 ? minutes + " мин." : (minutes + 59) / 60 + " ч.";
            return "Лимит сообщений помощнику — " + q.dayLimit() + " в сутки. Следующее сообщение можно отправить через " + wait;
        }
        if (q.hourLimit() > 0 && q.hourUsed() >= q.hourLimit())
            return "Лимит сообщений помощнику — " + q.hourLimit() + " в час. Следующее сообщение можно отправить через " + duration(q.retryAfterSeconds()) + ".";
        return "Помощнику можно написать " + q.burst() + " сообщения подряд, потом — одно раз в " + duration(q.intervalSeconds()) + ". Следующее сообщение можно отправить через " + duration(q.retryAfterSeconds()) + ".";
    }

    /** 240 → «4 мин», 200 → «3 мин 20 с», 40 → «40 с». */
    private static String duration(long seconds) {
        long m = seconds / 60, s = seconds % 60;
        return m == 0 ? s + " с" : s == 0 ? m + " мин" : m + " мин " + s + " с";
    }

    static int iterationTasks(int completedIterations) {
        return ITERATION_TASKS[Math.max(0, Math.min(completedIterations, ITERATION_TASKS.length - 1))];
    }

    private static Map<String, Object> skillView(Map<String, Object> row) {
        return Map.of("code", row.get("code"), "title", row.get("title"), "blockNo", row.get("block_no"));
    }

    /** Wrong passwords per typed login: 10 within 10 minutes lock that login's sign-in until the oldest one ages out. */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentLinkedDeque<Long>> loginFailures = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int LOGIN_FAILURES_MAX = 10;
    private static final long LOGIN_WINDOW_MS = 10 * 60_000L;
    private final String DUMMY_HASH = new BCryptPasswordEncoder().encode("not-a-password-" + java.util.UUID.randomUUID());

    @PostMapping("/auth/login")
    public Map<String, Object> login(@RequestBody Map<String, String> body, HttpServletResponse response) {
        String typed = body.get("login") == null ? "" : body.get("login").strip();
        var rows = db.queryForList("select id,login,password_hash,role,display_name,llm_enabled,hard_mode_allowed,hard_mode_on,ui_locale from users where login=?", typed);
        // Phones capitalise the first letter: «Ivanov» finds «ivanov» when no other login differs only in case.
        if (rows.isEmpty()) {
            var loose = db.queryForList("select id,login,password_hash,role,display_name,llm_enabled,hard_mode_allowed,hard_mode_on,ui_locale from users where lower(login)=lower(?)", typed);
            if (loose.size() == 1) rows = loose;
        }
        String key = typed.toLowerCase(java.util.Locale.ROOT);
        long now = System.currentTimeMillis();
        var failures = loginFailures.get(key);
        if (failures != null && failures.size() >= LOGIN_FAILURES_MAX && now - failures.peekFirst() < LOGIN_WINDOW_MS) {
            log.info("Sign-in of {} refused: {} wrong passwords within {} min", typed, failures.size(), LOGIN_WINDOW_MS / 60_000);
            throw bad("LOGIN_LOCKED", "Слишком много неверных паролей подряд. Подожди 10 минут или попроси преподавателя задать новый пароль");
        }
        // An unknown login costs the same bcrypt check: the answer time does not tell which logins exist.
        boolean ok = passwords.matches(body.getOrDefault("password", ""), rows.isEmpty() ? DUMMY_HASH : (String) rows.getFirst().get("password_hash")) && !rows.isEmpty();
        if (!ok) {
            var list = loginFailures.computeIfAbsent(key, k -> new java.util.concurrent.ConcurrentLinkedDeque<>());
            list.addLast(now);
            while (!list.isEmpty() && now - list.peekFirst() >= LOGIN_WINDOW_MS) list.pollFirst();
            while (list.size() > LOGIN_FAILURES_MAX) list.pollFirst();
            throw bad("INVALID_CREDENTIALS", "Неверный логин или пароль");
        }
        loginFailures.remove(key);
        var u = rows.getFirst();
        if ("STUDENT".equals(u.get("role"))) LogContext.student(u.get("id"), u.get("login"));
        else LogContext.admin(u.get("login"));
        String token = randomToken();
        db.update("insert into sessions(token_hash,user_id,expires_at) values(?,?,?)", Hashing.sha256(token), u.get("id"), Instant.now().plus(Duration.ofHours(sessionHours)).toString());
        response.addCookie(AuthFilter.sessionCookie(token, Duration.ofHours(sessionHours), secureCookie));
        return status(u);
    }

    /**
     * keepLessons=true: the student's open lessons stay open (a board test taken from his own account on the classroom PC).
     */
    @PostMapping("/auth/logout")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void logout(@RequestParam(name = "keepLessons", required = false) boolean keepLessons, HttpServletRequest r, HttpServletResponse p) {
        if (!keepLessons) finishOpenLessons(r);
        cookie(r).ifPresent(t -> db.update("delete from sessions where token_hash=?", Hashing.sha256(t)));
        Cookie c = new Cookie("adaptive_session", "");
        c.setPath("/api");
        c.setMaxAge(0);
        p.addCookie(c);
    }

    @GetMapping("/auth/me")
    public Map<String, Object> me(HttpServletRequest r) {
        return status(user(r));
    }

    /** Public: whether students' actions are recorded (Webvisor), so the sign-in form can say so. */
    @GetMapping("/auth/recording")
    public Map<String, Object> recording() {
        return Map.of("webvisor", metrikaCounter() != null);
    }

    private Long metrikaCounter() {
        String c = metrikaCounter == null ? "" : metrikaCounter.strip();
        return c.matches("\\d{1,12}") ? Long.parseLong(c) : null;
    }

    @GetMapping("/diagnostic")
    public Map<String, Object> diagnostic(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long id = uid(r);
        Language lang = Language.parse(language);
        boolean done = diagnosticDone(id, lang);
        var qs = db.queryForList("select id,ordinal,skill_code,prompt,options_json from diagnostic_questions where language=? order by ordinal", lang.name());
        if (done) return Map.of("completed", true, "questions", List.of());
        var texts = new ArrayList<String>();
        for (var q : qs) {
            texts.add((String) q.get("prompt"));
            for (Object option : (List<?>) json(q.get("options_json"))) texts.add((String) option);
        }
        texts.add("Не знаю");
        var translated = translations.cachedTexts(texts, "diagnostic");
        int at = 0;
        var questions = new ArrayList<Map<String, Object>>();
        for (var q : qs) {
            String prompt = translated.get(at++);
            var options = new ArrayList<String>();
            for (Object ignored : (List<?>) json(q.get("options_json"))) options.add(translated.get(at++));
            questions.add(Map.of("id", q.get("id"), "ordinal", q.get("ordinal"), "skillCode", q.get("skill_code"), "prompt", prompt, "options", options, "unknownOption", Map.of("label", translated.getLast())));
        }
        return Map.of("completed", false, "questions", questions);
    }

    @PostMapping("/diagnostic")
    @Transactional
    public Map<String, Object> submitDiagnostic(@RequestBody Map<String, Object> body, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long user = student(r);
        Language lang = Language.parse(language);
        if (diagnosticDone(user, lang)) throw bad("DIAGNOSTIC_ALREADY_COMPLETED", "Диагностика уже пройдена");
        @SuppressWarnings("unchecked") List<Map<String, Object>> answers = (List<Map<String, Object>>) body.get("answers");
        if (answers == null || answers.size() != count("select count(*) from diagnostic_questions where language=?", lang.name()))
            throw bad("INVALID_DIAGNOSTIC", "Нужны ответы на все вопросы");
        Map<Long, Integer> received = new HashMap<>();
        for (var a : answers) {
            long id = ((Number) a.get("questionId")).longValue();
            Integer choice = a.get("selectedOption") == null ? null : ((Number) a.get("selectedOption")).intValue();
            if (choice != null && (choice < 0 || choice > 3) || received.containsKey(id))
                throw bad("INVALID_DIAGNOSTIC", "Ответы должны быть уникальны и иметь допустимый вариант");
            received.put(id, choice);
        }
        var qs = db.queryForList("select id,correct_option,block_no from diagnostic_questions where language=?", lang.name());
        Map<Integer, int[]> score = new HashMap<>();
        for (var q : qs) {
            long qid = ((Number) q.get("id")).longValue();
            Integer selected = received.get(qid);
            if (!received.containsKey(qid)) throw bad("INVALID_DIAGNOSTIC", "Есть неизвестный вопрос");
            boolean ok = selected != null && selected.equals(((Number) q.get("correct_option")).intValue());
            db.update("insert into diagnostic_answers(user_id,question_id,selected_option,is_correct) values(?,?,?,?)", user, qid, selected, ok ? 1 : 0);
            int[] s = score.computeIfAbsent(((Number) q.get("block_no")).intValue(), x -> new int[2]);
            s[1]++;
            if (ok) s[0]++;
        }
        // Practice is chosen per topic now (see DiagnosticProfile); starting_block only records where the first gap is.
        var topics = diagnostics.store(user, lang);
        Integer start = db.query("select min(s.block_no) from skills s join diagnostic_skill_results d on d.skill_code=s.code and d.user_id=? where s.language=? and d.confirmed=0", rs -> {
            rs.next();
            int v = rs.getInt(1);
            return rs.wasNull() ? null : v;
        }, user, lang.name());
        db.update("insert into student_languages(user_id,language,diagnostic_completed_at,starting_block) values(?,?,?,?) on conflict(user_id,language) do update set diagnostic_completed_at=excluded.diagnostic_completed_at,starting_block=excluded.starting_block", user, lang.name(), Instant.now().toString(), start);
        long confirmed = topics.stream().filter(DiagnosticProfile.TopicResult::confirmed).count();
        return obj("completed", true, "startingBlock", start, "confirmedTopics", confirmed, "gapTopics", topics.size() - confirmed);
    }

    @GetMapping("/lessons/current")
    public Map<String, Object> current(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        return obj("lesson", active(uid(r), Language.parse(language)));
    }

    /** One lesson start at a time per student: parallel clicks/tabs got the same lesson or a 500 on the unique index. */
    private final java.util.concurrent.ConcurrentHashMap<Long, Object> startLocks = new java.util.concurrent.ConcurrentHashMap<>();

    @PostMapping("/lessons/start")
    public Map<String, Object> start(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long u = learner(r);
        synchronized (startLocks.computeIfAbsent(u, k -> new Object())) {
            return startLocked(u, Language.parse(language));
        }
    }

    private Map<String, Object> startLocked(long u, Language lang) {
        requireDiagnostic(u, lang);
        var current = active(u, lang);
        if (current != null) return Map.of("lesson", current);
        int n = count("select coalesce(max(lesson_number),0) from lessons where user_id=?", u) + 1;
        int inLanguage = count("select count(*) from lessons where user_id=? and language=?", u, lang.name()) + 1;
        db.update("insert into lessons(user_id,lesson_number,language,language_lesson_number,last_activity_at) values(?,?,?,?,?)", u, n, lang.name(), inLanguage, Instant.now().toString());
        return Map.of("lesson", active(u, lang));
    }

    @PostMapping("/lessons/{id}/activity")
    public Map<String, Object> lessonActivity(@PathVariable long id, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long user = learner(r);
        Language lang = Language.parse(language);
        String at = Instant.now().toString();
        if (db.update("update lessons set last_activity_at=? where id=? and user_id=? and language=? and finished_at is null", at, id, user, lang.name()) == 0)
            throw bad("LESSON_NOT_ACTIVE", "Активный урок не найден");
        return Map.of("lastActivityAt", at);
    }

    @PostMapping("/lessons/{id}/finish")
    public Map<String, Object> finish(@PathVariable long id, HttpServletRequest r) {
        long u = student(r);
        if (!finishLesson(u, id, "STUDENT")) throw bad("LESSON_NOT_ACTIVE", "Активный урок не найден");
        log.info("Lesson {} finished by the student", id);
        return Map.of("lesson", lesson(id));
    }

    /**
     * Logging out ends the student's open lessons in every course, as «Завершить урок» would.
     */
    private void finishOpenLessons(HttpServletRequest r) {
        if (!(r.getAttribute("user") instanceof Map<?, ?> user) || !"STUDENT".equals(user.get("role"))) return;
        long u = ((Number) user.get("id")).longValue();
        for (long id : db.queryForList("select id from lessons where user_id=? and finished_at is null", Long.class, u))
            if (finishLesson(u, id, "LOGOUT")) log.info("Lesson {} finished on logout", id);
    }

    /**
     * Finishes an open lesson. It does not wait for a /learning/next that is still preparing content: that request
     * notices the lesson is over and keeps what it generated (see nextLocked). Returns false if the lesson was not open.
     */
    private boolean finishLesson(long user, long lessonId, String reason) {
        int rows = db.update("update lessons set finished_at=?,finish_reason=? where id=? and user_id=? and finished_at is null",
                Instant.now().toString(), reason, lessonId, user);
        return afterFinishLesson(user, lessonId, rows);
    }

    boolean finishIdleLesson(long user, long lessonId, Object last, Object started) {
        int rows = db.update("update lessons set finished_at=?,finish_reason='IDLE' where id=? and user_id=? and finished_at is null and last_activity_at is ? and started_at is ?",
                Instant.now().toString(), lessonId, user, last, started);
        return afterFinishLesson(user, lessonId, rows);
    }

    private boolean afterFinishLesson(long user, long lessonId, int rows) {
        if (rows == 0) return false;
        queueUnsolvedRedos(user, lessonId);
        retakes.finishLesson(lessonId);
        practices.finishLesson(lessonId);
        return true;
    }

    /**
     * A code run, submission, new content or chat message restarts the open lesson's idle countdown.
     * Editor input updates the specific lesson through lessonActivity.
     */
    private void touch(long user, Language lang) {
        db.update("update lessons set last_activity_at=? where user_id=? and language=? and finished_at is null", Instant.now().toString(), user, lang.name());
    }

    /**
     * Finishes lessons without activity for idleMinutes, as «Завершить урок» would; called every minute by LessonIdleCloser.
     * Returns how many lessons were finished.
     */
    int finishIdleLessons(Instant now) {
        int finished = 0;
        for (var l : db.queryForList("select id,user_id,language,last_activity_at,started_at from lessons where finished_at is null")) {
            long user = ((Number) l.get("user_id")).longValue(), id = ((Number) l.get("id")).longValue();
            if (preparing.contains(user + ":" + l.get("language"))) continue;
            Instant last = lastActivity(l.get("last_activity_at"), l.get("started_at"));
            if (last == null || Duration.between(last, now).toMinutes() < idleMinutes) continue;
            if (finishIdleLesson(user, id, l.get("last_activity_at"), l.get("started_at"))) {
                finished++;
                log.info("Lesson {} of student {} finished after {} minutes without activity", id, user, idleMinutes);
            }
        }
        return finished;
    }

    /**
     * Not @Transactional on purpose: this request may wait for the LLM (explanation, task generation) and Piston
     * (verification) for tens of seconds. Holding a SQLite transaction that long blocked every other writer and ended in
     * SQLITE_BUSY. Each database step below is a single statement or a short transaction of its own.
     */
    @GetMapping("/learning/next")
    public Map<String, Object> next(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long userId = learner(r);
        Language lang = Language.parse(language);
        String key = userId + ":" + lang.name();
        var lock = lessonLock(key);
        lock.lock();
        try {
            touch(userId, lang);
            preparing.add(key);
            try {
                var open = active(userId, lang);
                Long lessonId = open == null ? null : ((Number) open.get("id")).longValue();
                var retake = lessonId == null ? null : retakes.active(lessonId);
                var practice = lessonId == null ? null : practices.active(lessonId);
                var response = withPractice(userId, lang, withRetake(userId, lang, nextLocked(userId, lang), retake), practice);
                if (response.get("lesson") instanceof Map<?, ?> lesson && lesson.get("id") instanceof Number id)
                    response.put("lessonTasks", LessonOutline.tasks(db, translations, id.longValue()));
                return response;
            } finally {
                preparing.remove(key);
                touch(userId, lang);
            }
        } finally {
            lock.unlock();
        }
    }

    /**
     * «Повторить тему»: starts a re-take of a closed topic in the open lesson (a lesson is started when none is open); the
     * lesson's unsolved task waits until the re-take ends. The next /learning/next gives its first task.
     */
    @PostMapping("/retakes")
    public Map<String, Object> startRetake(@RequestBody Map<String, Object> body, HttpServletRequest r) {
        long u = learner(r);
        Language lang = Language.parse(body.get("language") instanceof String l ? l : null);
        String skill = body.get("skillCode") instanceof String s ? s : "";
        if (count("select count(*) from skills where code=? and language=?", skill, lang.name()) == 0)
            throw bad("UNKNOWN_SKILL", "Тема не найдена");
        if (!retakes.closed(u, skill))
            throw bad("RETAKE_NOT_ALLOWED", "Повторить можно тему, которая уже освоена или подтверждена диагностикой");
        start(lang.name(), r);
        String key = u + ":" + lang.name();
        var lock = lessonLock(key);
        lock.lock();
        try {
            var lesson = active(u, lang);
            if (lesson == null) throw bad("NO_ACTIVE_LESSON", "Сначала начни урок");
            long lessonId = ((Number) lesson.get("id")).longValue();
            var practice = practices.active(lessonId);
            if (practice != null && practice.get("result") == null)
                throw bad("PRACTICE_RUNNING", "Идёт тренировочная аттестация — повторить тему можно, когда она закончится");
            if (practice != null)
                practices.finish(((Number) practice.get("id")).longValue(), TopicRetakes.DONE); // solved: over now, its waiting task comes back
            var open = retakes.active(lessonId);
            var current = unsolvedTask(lesson);
            boolean currentIsRetake = current != null && retakes.retakeOf(lessonId, ((Number) current.get("id")).longValue()) != null;
            Long paused = current == null || currentIsRetake ? null : ((Number) current.get("id")).longValue();
            if (open != null && !skill.equals(open.get("skill_code")) && open.get("paused_task_id") instanceof Number p)
                paused = p.longValue();
            long id = retakes.start(u, lessonId, skill, paused);
            touch(u, lang);
            return obj("retake", retakes.view(id));
        } finally {
            lock.unlock();
        }
    }

    /**
     * «Закончить повторение»: ends the student's open re-take; the paused task comes back. Returns its summary.
     */
    @PostMapping("/retakes/{id}/finish")
    public Map<String, Object> finishRetake(@PathVariable long id, HttpServletRequest r) {
        long u = learner(r);
        var rows = db.queryForList("select l.language from topic_retakes t join lessons l on l.id=t.lesson_id where t.id=? and t.user_id=? and t.kind=?", id, u, TopicRetakes.TOPIC);
        if (rows.isEmpty()) throw bad("RETAKE_NOT_FOUND", "Повторение не найдено");
        var lock = lessonLock(u + ":" + rows.getFirst().get("language"));
        lock.lock();
        try {
            var view = retakes.finish(id, TopicRetakes.STUDENT);
            return obj("retake", view == null ? retakes.view(id) : view);
        } finally {
            lock.unlock();
        }
    }

    /**
     * «Тренировочная аттестация» (AttestationPractice): one task of the attestation's size and kind with a 10-minute timer in
     * the open lesson; an open re-take ends first, the lesson's unsolved task waits. Starting while one runs returns it.
     */
    @GetMapping("/attestation-practice/dates")
    public Map<String, Object> practiceDates(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        learner(r);
        return obj("dates", practices.dates(Language.parse(language)));
    }

    @PostMapping("/attestation-practice")
    public Map<String, Object> startPractice(@RequestBody(required = false) Map<String, Object> body, HttpServletRequest r) {
        long u = learner(r);
        Language lang = Language.parse(body != null && body.get("language") instanceof String l ? l : null);
        var lock = lessonLock(u + ":" + lang.name());
        lock.lock();
        try {
            var lesson = active(u, lang);
            if (lesson == null) throw bad("NO_ACTIVE_LESSON", "Сначала начни урок");
            long lessonId = ((Number) lesson.get("id")).longValue();
            var open = practices.active(lessonId);
            if (open != null && open.get("result") == null)
                return obj("practice", practices.view(((Number) open.get("id")).longValue()));
            String date = null;
            if (body != null && body.containsKey("date")) {
                Object value = body.get("date");
                try {
                    // a date YYYY-MM-DD or «zachet» (AttestationVariants); whether this language has practice tasks for it, choose checks
                    if (!(value instanceof String text) || !AttestationVariants.ZACHET.equals(text) && !LocalDate.parse(text).toString().equals(text)) throw new IllegalArgumentException();
                    date = (String) value;
                } catch (RuntimeException e) {
                    throw bad("INVALID_PRACTICE_DATE", "Укажите дату в формате ГГГГ-ММ-ДД или zachet");
                }
            }
            var task = practices.choose(u, lessonId, lang, date);
            if (open != null)
                practices.finish(((Number) open.get("id")).longValue(), TopicRetakes.DONE); // solved, waiting for the next task: over now
            var retake = retakes.active(lessonId);
            if (retake != null) retakes.finish(((Number) retake.get("id")).longValue(), TopicRetakes.STUDENT);
            var current = unsolvedTask(lesson);
            long id = practices.start(u, lessonId, task, current == null ? null : ((Number) current.get("id")).longValue());
            touch(u, lang);
            return obj("practice", practices.view(id));
        } finally {
            lock.unlock();
        }
    }

    @PutMapping("/attestation-practice/{id}/draft")
    public Map<String, Object> savePracticeDraft(@PathVariable long id, @RequestBody(required = false) Map<String, Object> body, HttpServletRequest r) {
        long user = learner(r);
        if (body == null || !(body.get("code") instanceof String code) || code.length() > SOURCE_LIMIT)
            throw bad("INVALID_SOURCE", "Код должен быть строкой не длиннее " + SOURCE_LIMIT + " символов");
        return practices.saveDraft(id, user, code);
    }

    @GetMapping("/admin/students/{studentId}/attestation-practice/{practiceId}/draft")
    public Map<String, Object> teacherPracticeDraft(@PathVariable long studentId, @PathVariable long practiceId, HttpServletRequest r) {
        admin(r);
        return practices.teacherDraft(studentId, practiceId);
    }

    /**
     * «Завершить» a practice: NOT_SOLVED unless its task was solved; the waiting task comes back. Returns it, finished.
     */
    @PostMapping("/attestation-practice/{id}/finish")
    public Map<String, Object> finishPractice(@PathVariable long id, HttpServletRequest r) {
        long u = learner(r);
        var rows = db.queryForList("select l.language from topic_retakes t join lessons l on l.id=t.lesson_id where t.id=? and t.user_id=? and t.kind=?", id, u, AttestationPractice.KIND);
        if (rows.isEmpty()) throw bad("PRACTICE_NOT_FOUND", "Тренировочная аттестация не найдена");
        var lock = lessonLock(u + ":" + rows.getFirst().get("language"));
        lock.lock();
        try {
            var view = practices.finish(id, TopicRetakes.STUDENT);
            return obj("practice", view == null ? practices.view(id) : view);
        } finally {
            lock.unlock();
        }
    }

    /**
     * The re-take of a lesson task for the attempt's answer (its progress after this attempt), or null for a regular task.
     */
    private Map<String, Object> retakeView(long lessonId, long taskId) {
        Long id = retakes.retakeOf(lessonId, taskId);
        return id == null ? null : retakes.view(id);
    }

    /**
     * The practice of a lesson task (its state after this attempt), or null.
     */
    private Map<String, Object> practiceView(long lessonId, long taskId) {
        Long id = practices.practiceOf(lessonId, taskId);
        return id == null ? null : practices.view(id);
    }
    /** Cached explanation; LLM explanations from an older prompt version are regenerated when possible and kept otherwise. */

    private Map<String, Object> nextLocked(long userId, Language lang) {
        var lesson = active(userId, lang);
        if (lesson == null) throw bad("NO_ACTIVE_LESSON", "Сначала начни урок");
        long lessonId = ((Number) lesson.get("id")).longValue();
        var assigned = unsolvedTask(lesson);
        // A practice is over once its task is not the lesson's current one (solved, or gone): the task that waited comes back.
        var practice = practices.active(lessonId);
        if (practice != null) {
            long practiceId = ((Number) practice.get("id")).longValue();
            Long ofAssigned = assigned == null ? null : practices.practiceOf(lessonId, ((Number) assigned.get("id")).longValue());
            if (ofAssigned == null || ofAssigned != practiceId) {
                practices.finish(practiceId, practice.get("result") == null ? TopicRetakes.NO_TASK : TopicRetakes.DONE);
                assigned = unsolvedTask(lesson);
            }
        }
        if (assigned != null) return learningResponse(userId, lesson, assigned);
        var retake = retakes.active(lessonId);
        if (retake != null) {
            var response = retakeTask(userId, lesson, lang, retake);
            if (response != null) return response;
            var back = unsolvedTask(lesson); // the re-take is over: the task that waited for it comes back
            if (back != null) return learningResponse(userId, lesson, back);
        }
        boolean hard = hardModeActive(userId, lang);
        boolean fastBeforePreparation = accelerated.enabled(userId, lang.name());
        var redo = pendingRedo(userId, lang, hard);
        if (redo != null) {
            if (!assign(lesson, ((Number) redo.get("id")).longValue())) return lessonFinished(lesson);
            db.update("delete from pending_redos where user_id=? and task_id=?", userId, redo.get("id"));
            log.info("Assigned queued task {} ({}) to lesson {} of student {}", redo.get("id"), "GENERATED".equals(redo.get("reason")) ? "generated for a lesson finished during generation" : "credit revoked by the teacher", lesson.get("id"), userId);
            return learningResponse(userId, lesson, redo);
        }
        // Hard mode is a track of its own: the bank's algorithmic tasks one after another, apart from topics and repetitions.
        if (hard) return hardTrack(userId, lesson, lang);
        var skill = nextSkill(userId, lang, ((Number) lesson.get("number")).intValue(), ((Number) lesson.get("id")).longValue());
        if (skill == null)
            return obj("lesson", lesson, "skill", null, "explanation", null, "task", null, "reason", remainingTopics(userId, lang) == 0 ? "COURSE_COMPLETE" : "NO_DUE_SKILL", "llm", llm(userId, lang));
        String skillCode = (String) skill.get("code");
        Object explanation = explanation(userId, skillCode);
        // The lesson may have been finished (by the student, an admin or a logout) while the explanation was generated;
        // the explanation is saved for the topic, a task is chosen in the next lesson.
        if (!stillActive(lessonId)) return lessonFinished(lesson);
        // Switching the mode does not wait for this request (see myHardMode): it may have switched while the explanation was prepared.
        if (hardModeActive(userId, lang)) return hardTrack(userId, lesson, lang);
        if (fastBeforePreparation != accelerated.enabled(userId, lang.name())) return nextLocked(userId, lang);
        // The final iteration of a topic outside block 0 is an integrative task (IntegrativeTasks); without one in the pool — as before.
        var integrative = integratives.next(userId, lessonId, skillCode, fastBeforePreparation);
        if (integrative != null) {
            if (!assignForMode(lesson, ((Number) integrative.get("id")).longValue(), userId, lang, fastBeforePreparation)) {
                if (stillActive(lessonId)) return nextLocked(userId, lang);
                return lessonFinished(lesson);
            }
            return obj("lesson", lesson, "skill", translatedSkill(skill), "explanation", translatedExplanation(explanation), "task", taskView(userId, integrative));
        }
        int difficulty = targetDifficulty(userId, lessonId, skillCode, fastBeforePreparation);
        var tasks = availableTasks(userId, lesson, skillCode, difficulty);
        Long generatedTaskId = null;
        if (!hasDifficulty(tasks, difficulty)) {
            // A variant of a story the student solved is the same task with other numbers: a new task is wanted instead.
            if (tasks.stream().anyMatch(t -> t.get("difficulty") instanceof Number d && d.intValue() == difficulty))
                log.info("New task wanted for skill={} difficulty={}: only variants of solved stories remain at this difficulty", skillCode, difficulty);
            // Generate the missing step of the easy→hard ladder; fall back to the nearest bank task when generation is impossible.
            var generated = generate(userId, lessonId, lang, skillCode, difficulty, explanation, false);
            generatedTaskId = generated.taskId();
            String reason = generated.reason();
            if (generated.attempted()) tasks = availableTasks(userId, lesson, skillCode, difficulty);
            if (!stillActive(lessonId)) return lessonFinished(lesson, userId, generatedTaskId);
            if (tasks.isEmpty()) return "RUNNER_UNAVAILABLE".equals(reason)
                    ? obj("lesson", lesson, "skill", translatedSkill(skill), "explanation", translatedExplanation(explanation), "task", null, "reason", reason, "llm", llm(userId, lang), "runner", runner(lang))
                    : obj("lesson", lesson, "skill", translatedSkill(skill), "explanation", translatedExplanation(explanation), "task", null, "reason", reason == null ? "NO_TASK_AVAILABLE" : reason, "llm", llm(userId, lang));
        }
        if (fastBeforePreparation != accelerated.enabled(userId, lang.name())) { queueGenerated(userId, generatedTaskId); return nextLocked(userId, lang); }
        // Switched to hard mode while the task was prepared: a freshly generated task waits in the queue for regular mode.
        if (hardModeActive(userId, lang)) {
            queueGenerated(userId, generatedTaskId);
            return hardTrack(userId, lesson, lang);
        }
        var task = tasks.getFirst();
        if (!assignForMode(lesson, ((Number) task.get("id")).longValue(), userId, lang, fastBeforePreparation)) {
            if (stillActive(lessonId)) { queueGenerated(userId, generatedTaskId); return nextLocked(userId, lang); }
            return lessonFinished(lesson, userId, generatedTaskId);
        }
        if (storySolved(task))
            log.info("Assigned task {} (another variant of the solved story {}) to lesson {} of student {}: no task of an unsolved story is left", task.get("id"), ((String) task.get("story")).split(":")[1], lessonId, userId);
        return obj("lesson", lesson, "skill", translatedSkill(skill), "explanation", translatedExplanation(explanation), "task", taskView(userId, task));
    }

    /**
     * Generates a task of the skill and difficulty (GENERATION_ATTEMPTS tries), as the lesson's next or a re-take's task.
     */
    private Generated generate(long userId, long lessonId, Language lang, String skillCode, int difficulty, Object explanation, boolean retake) {
        if (!tutor.status(userId).available()) return new Generated(null, "NO_TASK_AVAILABLE", false);
        if (!llmSettings.taskGenerationAllowed()) {
            log.info("Task generation skipped for skill={}: course-wide task generation limit reached", skillCode);
            return new Generated(null, "LLM_RATE_LIMITED", false);
        }
        if (!codeRunner.status(lang).available()) return new Generated(null, "RUNNER_UNAVAILABLE", false);
        String reason = null;
        Long generatedTaskId = null;
        var brief = CourseBriefs.brief(db, userId, skillCode, difficulty, explanation instanceof Map<?, ?> m ? (String) m.get("content") : null, false, retake);
        for (int attempt = 1; attempt <= GENERATION_ATTEMPTS && generatedTaskId == null; attempt++)
            try {
                if (attempt > 1 && !stillActive(lessonId)) break; // no new attempts for a finished lesson
                log.info("Generating task: skill={} language={} difficulty={} attempt={}/{}{}", skillCode, lang, difficulty, attempt, GENERATION_ATTEMPTS, retake ? " (re-take)" : "");
                generatedTaskId = storeGeneratedTask(contentGenerator.generateTask(userId, brief), difficulty, lang, false);
                markTaskOutcome(userId, skillCode, "ACCEPTED");
                log.info("Generated task {} accepted for skill={} difficulty={}", generatedTaskId, skillCode, difficulty);
            } catch (InvalidGeneratedContentException e) {
                markTaskOutcome(userId, skillCode, "REJECTED");
                log.warn("Generated task rejected (skill={}, attempt {}/{}): {}", skillCode, attempt, GENERATION_ATTEMPTS, e.getMessage());
            } catch (LlmUnavailableException e) {
                log.warn("Task generation unavailable for skill={}: {}", skillCode, e.getMessage());
                reason = "NO_TASK_AVAILABLE";
                break;
            }
        if (generatedTaskId == null && reason == null) reason = "LLM_GENERATION_FAILED_VALIDATION";
        return new Generated(generatedTaskId, reason, true);
    }

    /**
     * The next task of an open re-take (TopicRetakes): its step's difficulty, a new story or a generated task, a variant
     * of a solved story last. Null when the re-take is over — all its tasks were solved, or nothing is left to give — and
     * the lesson goes on as usual.
     */
    private Map<String, Object> retakeTask(long userId, Map<String, Object> lesson, Language lang, Map<String, Object> retake) {
        long retakeId = ((Number) retake.get("id")).longValue(), lessonId = ((Number) lesson.get("id")).longValue();
        String skillCode = (String) retake.get("skill_code");
        int difficulty = retakes.nextDifficulty(retakeId);
        if (difficulty == 0) {
            retakes.finish(retakeId, TopicRetakes.DONE);
            return null;
        }
        var tasks = retakes.candidates(userId, lessonId, skillCode, difficulty);
        if (!TopicRetakes.fresh(tasks, difficulty)) {
            var generated = generate(userId, lessonId, lang, skillCode, difficulty, explanation(userId, skillCode), true);
            if (!stillActive(lessonId)) return lessonFinished(lesson, userId, null);
            if (generated.taskId() != null) tasks = retakes.candidates(userId, lessonId, skillCode, difficulty);
        }
        if (tasks.isEmpty()) {
            retakes.finish(retakeId, TopicRetakes.NO_TASK);
            return null;
        }
        var task = tasks.getFirst();
        long taskId = ((Number) task.get("id")).longValue();
        if (!assign(lesson, taskId)) return lessonFinished(lesson);
        retakes.mark(lessonId, taskId, retakeId);
        if (TopicRetakes.similar(task))
            log.info("Re-take {}: task {} is another variant of the solved story {}, nothing newer is left", retakeId, taskId, ((String) task.get("story")).split(":")[1]);
        var row = db.queryForMap("select t.id,t.title,t.statement,t.starter_code,t.mode,ts.skill_code,s.title as skill_title,s.block_no from tasks t join task_target_skills ts on ts.task_id=t.id and ts.skill_code=? join skills s on s.code=ts.skill_code where t.id=?", skillCode, taskId);
        return learningResponse(userId, lesson, row);
    }

    /**
     * Adds the re-take to a /learning/next answer: «retake» while the given task is one of an open re-take (with «similar»
     * for a variant of a solved story), «retakeDone» — the summary of the re-take that was open before and is over now.
     */
    private Map<String, Object> withRetake(long userId, Language lang, Map<String, Object> response, Map<String, Object> before) {
        if (before != null) {
            long id = ((Number) before.get("id")).longValue();
            var view = retakes.view(id);
            if (Boolean.TRUE.equals(view.get("finished"))) response.put("retakeDone", view);
        }
        var lesson = active(userId, lang);
        if (lesson != null && response.get("task") instanceof Map<?, ?> task) {
            Long retakeId = retakes.retakeOf(((Number) lesson.get("id")).longValue(), ((Number) task.get("id")).longValue());
            if (retakeId != null) {
                var view = retakes.view(retakeId);
                view.put("similar", similarTask(userId, ((Number) task.get("id")).longValue()));
                response.put("retake", view);
            }
        }
        return response;
    }

    /**
     * Adds the attestation practice to a /learning/next answer: «practice» while the given task is the open practice's,
     * «practiceDone» — the practice that was open before and is over now (once).
     */
    private Map<String, Object> withPractice(long userId, Language lang, Map<String, Object> response, Map<String, Object> before) {
        if (before != null) {
            var view = practices.view(((Number) before.get("id")).longValue());
            if (Boolean.TRUE.equals(view.get("finished"))) response.put("practiceDone", view);
        }
        var lesson = active(userId, lang);
        if (lesson != null && response.get("task") instanceof Map<?, ?> task) {
            var view = practiceView(((Number) lesson.get("id")).longValue(), ((Number) task.get("id")).longValue());
            if (view != null) response.put("practice", view);
        }
        return response;
    }

    /**
     * Whether another variant of this bank task's story is credited to the student: «похожая на решённую».
     */
    private boolean similarTask(long userId, long taskId) {
        return count("select count(*) from tasks t join tasks s on s.source='CURATED' and s.id<>t.id and t.external_key like 'curated:%:%' and substr(s.external_key,1,8+instr(substr(t.external_key,9),':'))=substr(t.external_key,1,8+instr(substr(t.external_key,9),':')) "
                             + "join successful_task_credit c on c.task_id=s.id and c.user_id=? where t.id=? and t.source='CURATED'", userId, taskId) > 0;
    }

    /**
     * Hard mode: the next unsolved task of the hard bank (Exercism; generated hard tasks are not trusted and not used), in
     * course order, easier first — whatever topics are due. A task replaced earlier in the lesson comes back. Nothing is
     * generated; when the bank is solved, the lesson says so.
     */
    private Map<String, Object> hardTrack(long userId, Map<String, Object> lesson, Language lang) {
        var rows = db.queryForList("select t.id,t.title,t.statement,t.starter_code,t.mode,ts.skill_code,s.title as skill_title,s.block_no from tasks t join task_target_skills ts on ts.task_id=t.id join skills s on s.code=ts.skill_code "
                                           + "where t.active=1 and t.mode='HARD' and coalesce(t.source,'')<>'LLM' and t.language=? and not exists(select 1 from successful_task_credit c where c.user_id=? and c.task_id=t.id) "
                                           + "order by s.block_no,s.sort_order,t.difficulty is null,t.difficulty,t.id limit 1", lang.name(), userId);
        if (rows.isEmpty())
            return obj("lesson", lesson, "skill", null, "explanation", null, "task", null, "reason", "HARD_BANK_COMPLETE", "llm", llm(userId, lang));
        var task = rows.getFirst();
        if (!assign(lesson, ((Number) task.get("id")).longValue())) return lessonFinished(lesson);
        log.info("Assigned hard task {} (skill={}) to lesson {} of student {}", task.get("id"), task.get("skill_code"), lesson.get("id"), userId);
        return learningResponse(userId, lesson, task);
    }

    private boolean stillActive(long lessonId) {
        return count("select count(*) from lessons where id=? and finished_at is null", lessonId) > 0;
    }

    /**
     * Assigns a task only to a lesson that is still open: a finish can land at any moment while content is prepared. A task replaced earlier in the lesson comes back.
     */
    private boolean assign(Map<String, Object> lesson, long taskId) {
        return db.update("insert into lesson_tasks(lesson_id,task_id) select ?,? where exists(select 1 from lessons where id=? and finished_at is null) on conflict(lesson_id,task_id) do update set replaced_at=null", lesson.get("id"), taskId, lesson.get("id")) > 0
                || count("select count(*) from lesson_tasks x join lessons l on l.id=x.lesson_id where x.lesson_id=? and x.task_id=? and x.replaced_at is null and l.finished_at is null", lesson.get("id"), taskId) > 0;
    }

    private boolean assignForMode(Map<String, Object> lesson, long taskId, long user, Language lang, boolean fast) {
        return db.update("insert into lesson_tasks(lesson_id,task_id) select ?,? where exists(select 1 from lessons where id=? and finished_at is null) and coalesce((select accelerated_mode from student_languages where user_id=? and language=?),0)=? on conflict(lesson_id,task_id) do update set replaced_at=null", lesson.get("id"), taskId, lesson.get("id"), user, lang.name(), fast ? 1 : 0) > 0;
    }

    private Map<String, Object> lessonFinished(Map<String, Object> lesson) {
        return obj("lesson", lesson(((Number) lesson.get("id")).longValue()), "skill", null, "explanation", null, "task", null, "reason", "LESSON_FINISHED");
    }

    /**
     * A task generated for a lesson that ended meanwhile is reserved: the student gets it first in the next lesson of the course.
     */
    private Map<String, Object> lessonFinished(Map<String, Object> lesson, long userId, Long generatedTaskId) {
        if (generatedTaskId != null)
            log.info("Lesson {} was finished during generation; task {} is kept for the student's next lesson", lesson.get("id"), generatedTaskId);
        queueGenerated(userId, generatedTaskId);
        return lessonFinished(lesson);
    }

    private void queueGenerated(long userId, Long generatedTaskId) {
        if (generatedTaskId != null)
            db.update("insert or ignore into pending_redos(user_id,task_id,reason) values(?,?,'GENERATED')", userId, generatedTaskId);
    }

    private Map<String, Object> unsolvedTask(Map<String, Object> lesson) {
        var rows = db.queryForList("select t.id,t.title,t.statement,t.starter_code,t.mode,ts.skill_code, s.title as skill_title,s.block_no from lesson_tasks lt join tasks t on t.id=lt.task_id join task_target_skills ts on ts.task_id=t.id join skills s on s.code=ts.skill_code where lt.lesson_id=? and lt.replaced_at is null and t.active=1 and not exists(select 1 from submissions x where x.lesson_id=lt.lesson_id and x.task_id=lt.task_id and x.passed=1) order by lt.rowid desc limit 1", lesson.get("id"));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    /**
     * The oldest task the teacher sent back that is still active; retired ones are dropped from the queue. A task generated for a finished lesson waits for its own mode.
     */
    private Map<String, Object> pendingRedo(long userId, Language lang, boolean hard) {
        db.update("delete from pending_redos where user_id=? and task_id in (select id from tasks where active=0)", userId);
        var rows = db.queryForList("select t.id,t.title,t.statement,t.starter_code,t.mode,ts.skill_code,s.title as skill_title,s.block_no,p.reason from pending_redos p join tasks t on t.id=p.task_id join task_target_skills ts on ts.task_id=t.id join skills s on s.code=ts.skill_code where p.user_id=? and t.language=? and (coalesce(p.reason,'')<>'GENERATED' or t.mode=?) order by p.created_at,p.task_id limit 1", userId, lang.name(), hard ? "HARD" : "NORMAL");
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private Map<String, Object> learningResponse(long userId, Map<String, Object> lesson, Map<String, Object> task) {
        String skillCode = (String) task.get("skill_code");
        Object explanation = "HARD".equals(task.get("mode")) || AttestationBank.PRACTICE.mode().equals(task.get("mode")) ? cachedExplanation(skillCode) : explanation(userId, skillCode);
        return obj("lesson", lesson, "skill", Map.of("code", skillCode, "title", translations.text((String) task.get("skill_title"), "skill-title", List.of()), "blockNo", task.get("block_no")), "explanation", translatedExplanation(explanation), "task", taskView(userId, task));
    }

    /**
     * redo: the teacher cancelled this student's accepted solution, so the task is being solved again.
     */
    private boolean redo(long userId, Object taskId) {
        return count("select count(*) from submissions s join lessons l on l.id=s.lesson_id where l.user_id=? and s.task_id=? and s.revoked_at is not null", userId, taskId) > 0;
    }

    private Map<String, Object> taskView(long userId, Map<String, Object> task) {
        boolean redo = redo(userId, task.get("id"));
        return obj("id", task.get("id"), "title", translations.text((String) task.get("title"), "task-title", List.of()), "statement", translations.taskStatement((String) task.get("statement"), task.get("id")), "starterCode", task.get("starter_code"), "redo", redo, "attempts", CheckFeedback.attempts(db, userId, task.get("id")), "draft", TaskDrafts.draft(db, userId, task.get("id")), "hard", "HARD".equals(task.get("mode")), "integrative", AttestationBank.INTEGRATIVE.mode().equals(task.get("mode")));
    }

    /**
     * Unsolved bank tasks for the skill. A curated task («curated:<slug>:<n>») is one of the variants of the story <slug>
     * (same wording, other values); any other task is a story of its own. Tasks of stories the student has not solved yet
     * come first; then the requested difficulty, the nearest one, legacy tasks without difficulty last; stories in bank
     * order; the variants of one story in an order of their own for each student (see variantOrder).
     */
    private List<Map<String, Object>> availableTasks(long userId, Map<String, Object> lesson, String skillCode, int difficulty) {
        long[] variants = variantOrder(userId);
        return db.queryForList("with candidates as (select t.id,t.title,t.statement,t.starter_code,t.difficulty,t.mode,"
                                       + "case when t.source='CURATED' and t.external_key like 'curated:%:%' then substr(t.external_key,1,8+instr(substr(t.external_key,9),':')) end as story "
                                       + "from tasks t join task_target_skills ts on ts.task_id=t.id where t.active=1 and t.mode='NORMAL' and ts.skill_code=? and not exists(select 1 from successful_task_credit c where c.user_id=? and c.task_id=t.id) and not exists(select 1 from lesson_tasks x where x.lesson_id=? and x.task_id=t.id) and not exists(select 1 from task_prerequisite_skills req where req.task_id=t.id and not exists(select 1 from student_skills p where p.user_id=? and p.skill_code=req.skill_code and p.mastered=1))) "
                                       + "select c.*,c.story is not null and exists(select 1 from successful_task_credit x join tasks s on s.id=x.task_id where x.user_id=? and s.source='CURATED' and substr(s.external_key,1,length(c.story))=c.story) as story_solved,"
                                       + "coalesce((select min(s.id) from tasks s where s.source='CURATED' and substr(s.external_key,1,length(c.story))=c.story),c.id) as story_first "
                                       + "from candidates c order by story_solved, c.difficulty is null, abs(c.difficulty-?), c.difficulty, story_first, (c.id%?*?+?)%?, c.id",
                               skillCode, userId, lesson.get("id"), userId, userId, difficulty, VARIANT_PRIME, variants[0], variants[1], VARIANT_PRIME);
    }

    /**
     * Step inside the current iteration: the next one of ITERATION_STEPS for this iteration (repetitions start harder).
     */
    private int targetDifficulty(long userId, long lessonId, String skillCode, boolean acceleratedMode) {
        var done = db.queryForList("select completed_iterations from student_skills where user_id=? and skill_code=?", Integer.class, userId, skillCode);
        int completed = done.isEmpty() || done.getFirst() == null ? 0 : done.getFirst();
        if (completed == 1 && acceleratedMode) return 3;
        // An iteration finished in this lesson already counts in completed; the lesson's further tasks keep its hardest step.
        int[] steps = ITERATION_STEPS[Math.max(0, Math.min(completed, ITERATION_STEPS.length - 1))];
        if (count("select count(*) from skill_iterations where user_id=? and skill_code=? and lesson_id=?", userId, skillCode, lessonId) > 0)
            return 3;
        int successes = count("select coalesce(max(iteration_successes),0) from student_skills where user_id=? and skill_code=?", userId, skillCode);
        return steps[Math.min(successes, steps.length - 1)];
    }

    private int solvedInLesson(long userId, long lessonId, String skillCode) {
        return count("select count(distinct c.task_id) from successful_task_credit c join task_target_skills ts on ts.task_id=c.task_id join submissions s on s.task_id=c.task_id and s.lesson_id=? and s.passed=1 where c.user_id=? and ts.skill_code=? and not exists(select 1 from lesson_tasks rt where rt.lesson_id=s.lesson_id and rt.task_id=c.task_id and rt.retake_id is not null)", lessonId, userId, skillCode);
    }

    private ContentBrief brief(long userId, String skillCode, int difficulty, String explanation) {
        return CourseBriefs.brief(db, userId, skillCode, difficulty, explanation);
    }

    /**
     * Hard mode works only while the teacher has not forbidden it (hard_mode_allowed, 1 by default since V55).
     */
    private boolean hardModeOn(long userId) {
        return count("select count(*) from users where id=? and hard_mode_allowed=1 and hard_mode_on=1", userId) > 0;
    }

    /**
     * Topics of a course the student has not been through yet: no completed iteration, not mastered and not confirmed
     * by the diagnostic. Hard mode opens in a course only when this is 0 — its tasks may use anything from the course.
     */
    private int hardModeRemaining(long userId, Language lang) {
        return count("select count(*) from skills s where s.language=? and not exists(select 1 from student_skills x where x.user_id=? and x.skill_code=s.code and (x.completed_iterations>=1 or x.mastered=1)) "
                             + "and not exists(select 1 from diagnostic_skill_results d where d.user_id=? and d.skill_code=s.code and d.confirmed=1)", lang.name(), userId, userId);
    }

    /**
     * Hard mode in this course: switched on, allowed, and the course passed once.
     */
    private boolean hardModeActive(long userId, Language lang) {
        return hardModeOn(userId) && hardModeRemaining(userId, lang) == 0;
    }

    private Map<String, Object> hardModeCourses(long userId) {
        var courses = new LinkedHashMap<String, Object>();
        for (Language lang : Language.values()) {
            int remaining = hardModeRemaining(userId, lang);
            courses.put(lang.name(), Map.of("ready", remaining == 0, "remaining", remaining));
        }
        return courses;
    }

    /**
     * A hard task never waits for the LLM: the topic's explanation if there is one, otherwise none.
     */
    private Map<String, Object> translatedSkill(Map<String, Object> skill) {
        var result = new LinkedHashMap<>(skill);
        if (result.get("title") instanceof String title) result.put("title", translations.text(title, "skill-title", List.of()));
        return result;
    }

    private Object translatedExplanation(Object explanation) {
        if (!(explanation instanceof Map<?, ?> map) || !(map.get("content") instanceof String content)) return explanation;
        return Map.of("content", translations.text(content, "explanation", List.of()), "source", map.get("source"));
    }

    private Object cachedExplanation(String skillCode) {
        var rows = db.queryForList("select content,source from explanations where skill_code=?", skillCode);
        return rows.isEmpty() ? null : Map.of("content", rows.getFirst().get("content"), "source", rows.getFirst().get("source"));
    }

    private Object explanation(long studentId, String skillCode) {
        var rows = db.queryForList("select content,source,prompt_version from explanations where skill_code=?", skillCode);
        var cached = rows.isEmpty() ? null : rows.getFirst();
        boolean stale = cached != null && "LLM".equals(cached.get("source")) && ((Number) cached.get("prompt_version")).intValue() < LearningContentGenerator.EXPLANATION_PROMPT_VERSION;
        if (cached != null && !stale) return Map.of("content", cached.get("content"), "source", cached.get("source"));
        var generated = generatedExplanation(studentId, skillCode);
        if (generated != null) return generated;
        return cached == null ? null : Map.of("content", cached.get("content"), "source", cached.get("source"));
    }

    private Map<String, Object> generatedExplanation(long studentId, String skillCode) {
        if (!tutor.status(studentId).available()) return null;
        if (!llmSettings.explanationGenerationAllowed()) {
            log.info("Explanation generation for {} skipped: course-wide explanation limit reached", skillCode);
            return null;
        }
        return contentGenerator.generateExplanation(studentId, brief(studentId, skillCode, 1, null))
                .filter(ex -> skillCode.equals(ex.skillCode()) && ex.content() != null && !ex.content().isBlank())
                .map(ex -> {
                    db.update("insert into explanations(skill_code,content,source,prompt_version) values(?,?,'LLM',?) on conflict(skill_code) do update set content=excluded.content,source=excluded.source,prompt_version=excluded.prompt_version", skillCode, ex.content(), LearningContentGenerator.EXPLANATION_PROMPT_VERSION);
                    return Map.<String, Object>of("content", ex.content(), "source", "LLM");
                }).orElse(null);
    }

    /**
     * Stores a generated task only after its reference solution passes its own checks; every rejection names the reason for the logs.
     */
    private long storeGeneratedTask(GeneratedTask task, int difficulty, Language lang) {
        return storeGeneratedTask(task, difficulty, lang, false);
    }

    /**
     * hard: an algorithmic stdin/stdout task for hard mode; regular tasks never read input (students have not learned it).
     */
    private long storeGeneratedTask(GeneratedTask task, int difficulty, Language lang, boolean hard) {
        if (task == null) throw rejected("empty response");
        String kind = task.goal() == null ? "" : task.goal().path("kind").asText();
        if (hard != "IO_BEHAVIOR".equals(kind))
            throw rejected(hard ? "hard task must read input and be checked on several inputs (IO_BEHAVIOR), got " + kind : "regular task must not read input (IO_BEHAVIOR is for hard mode)");
        if (blank(task.skillCode()) || blank(task.title()) || blank(task.statement()))
            throw rejected("missing skillCode, title or statement");
        boolean platformCases = "FUNCTION_BEHAVIOR".equals(kind) || "IO_BEHAVIOR".equals(kind);
        if (!platformCases && (blank(task.testSource()) || !validHarness(lang, task.testSource())))
            throw rejected("test harness does not follow the " + lang.title + " contract");
        if (blank(task.testFileName()) || blank(task.referenceSolutionSource()))
            throw rejected("missing testFileName or referenceSolutionSource");
        if (task.targetSkillCodes() == null || !task.targetSkillCodes().contains(task.skillCode()) || task.prerequisiteSkillCodes() == null)
            throw rejected("targetSkillCodes must contain " + task.skillCode());
        if (count("select count(*) from skills where code=? and language=?", task.skillCode(), lang.name()) == 0)
            throw rejected("unknown " + lang.title + " skill " + task.skillCode());
        for (String target : task.targetSkillCodes())
            if (count("select count(*) from skills where code=?", target) == 0)
                throw rejected("unknown target skill " + target);
        for (String prerequisite : task.prerequisiteSkillCodes())
            if (count("select count(*) from skills where code=?", prerequisite) == 0)
                throw rejected("unknown prerequisite skill " + prerequisite);
        String leak = internalTerm(task.statement());
        if (leak != null) throw rejected("statement mentions platform internals: " + leak);
        if (!hard) {
            var late = CourseConstructs.beyondTopic(db, lang, task.skillCode(), task.goal(), task.testSource(), task.starterCode(), task.referenceSolutionSource());
            if (!late.isEmpty())
                throw rejected("task needs what the student has not been taught yet: " + CourseConstructs.describe(lang, late));
        }
        if (!codeRunner.configured())
            throw new LlmUnavailableException("Piston is required to validate generated content");
        // Piston runs (reference and wrong solutions) happen here, outside any transaction.
        var verified = verifier.verify(lang, task);
        // The task and its skill links appear together or not at all.
        return tx.execute(status -> {
            long taskId = db.queryForObject("insert into tasks(skill_code,title,statement,starter_code,test_source,test_file_name,difficulty,language,source,goal_json,quality_version,mode) values(?,?,?,?,?,?,?,?,'LLM',?,?,?) returning id", Long.class, task.skillCode(), task.title(), task.statement(), task.starterCode() == null ? "" : task.starterCode(), verified.testSource(), task.testFileName(), difficulty, lang.name(), verified.goalJson(), LearningContentGenerator.TASK_QUALITY_VERSION, hard ? "HARD" : "NORMAL");
            for (String target : new LinkedHashSet<>(task.targetSkillCodes()))
                db.update("insert into task_target_skills(task_id,skill_code) values(?,?)", taskId, target);
            for (String prerequisite : new LinkedHashSet<>(task.prerequisiteSkillCodes()))
                db.update("insert into task_prerequisite_skills(task_id,skill_code) values(?,?)", taskId, prerequisite);
            for (var c : verified.cases())
                db.update("insert into task_cases(task_id,ordinal,input,expected,is_public) values(?,?,?,?,?)", taskId, c.ordinal(), c.input(), c.expected(), c.isPublic() ? 1 : 0);
            return taskId;
        });
    }

    /**
     * Links validation to the most recent TASK call of this student and skill (turns of one student are serialized).
     */
    private void markTaskOutcome(long userId, String skillCode, String outcome) {
        db.update("update llm_calls set outcome=? where id=(select max(id) from llm_calls where user_id=? and purpose='TASK' and skill_code=? and status='OK' and outcome is null)", outcome, userId, skillCode);
    }

    /**
     * Not @Transactional: the Piston run (up to ~20 s) happens between a read-only validation and one short write transaction.
     */
    /** Checks running now: student:task:source — the same solution sent twice at once (two tabs, a double click) is checked once. */
    private final java.util.Set<String> attemptsInFlight = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @PostMapping("/attempts")
    public ResponseEntity<?> attempt(@RequestBody Map<String, Object> body, HttpServletRequest r) {
        long u = learner(r);
        if (!(body.get("taskId") instanceof Number taskNumber)) throw bad("INVALID_REQUEST", "Неверный формат запроса");
        String key = u + ":" + taskNumber.longValue() + ":" + Hashing.sha256(String.valueOf(body.get("sourceCode")));
        if (!attemptsInFlight.add(key)) throw bad("ATTEMPT_IN_PROGRESS", "Это решение уже проверяется — дождись результата");
        try { return attemptChecked(body, r, u, taskNumber); } finally { attemptsInFlight.remove(key); }
    }

    private ResponseEntity<?> attemptChecked(Map<String, Object> body, HttpServletRequest r, long u, Number taskNumber) {
        long received = System.nanoTime();
        long task = taskNumber.longValue();
        var taskRows = db.queryForList("select test_source,active,language,goal_json,title,statement,starter_code,skill_code from tasks where id=?", task);
        Language lang = taskRows.isEmpty() ? Language.JAVA : Language.of(taskRows.getFirst().get("language"));
        var l = active(u, lang);
        if (l == null) throw bad("NO_ACTIVE_LESSON", "Сначала начни урок");
        touch(u, lang);
        if (count("select count(*) from lesson_tasks where lesson_id=? and task_id=? and replaced_at is null", l.get("id"), task) == 0)
            throw bad("TASK_NOT_IN_LESSON", "Задача не назначена этому уроку");
        if (taskRows.isEmpty() || ((Number) taskRows.getFirst().get("active")).intValue() != 1)
            throw bad("TASK_UPDATED", "Задача обновлена. Открой следующую задачу.");
        String source = (String) body.get("sourceCode");
        if (!codeRunner.status(lang).available())
            return ResponseEntity.status(503).body(Map.of("error", "RUNNER_UNAVAILABLE", "message", translations.text("Проверка " + lang.title + " сейчас недоступна", "system-error", List.of()), "runner", runner(lang)));
        var console = consoleAsync(lang, source);
        var taskRow = taskRows.getFirst();
        TaskGoal goal = TaskGoal.fromJson(JSON, (String) taskRow.get("goal_json"));
        String testSource = (String) taskRow.get("test_source");
        long testsStarted = System.nanoTime();
        SolutionReview review = null;
        String grader = "TESTS";
        var cases = taskCases(task);
        PistonCodeRunner.Run result;
        // Function and input/output tasks: the recorded cases (every example and a random sample of hidden ones).
        if (!cases.isEmpty()) {
            var sample = TestCases.sample(cases, random);
            result = checkSubmission(lang, console, () -> verifier.runCases(lang, source, goal, sample));
        }
        else if (goal != null && goal.kind() == TaskGoal.Kind.FIXED_ARITHMETIC) {
            // «Calculate»: the output decides whether the answer is right; whether it was calculated is the LLM's question,
            // and the syntax tree's when the LLM cannot be asked.
            result = checkSubmission(lang, console, () -> verifier.runOutputOnly(lang, source, testSource, goal));
            if (result.passed()) {
                review = calculationReview(u, lang, taskRow, source, goal);
                if (review != null) {
                    grader = "LLM";
                    if (!review.accepted())
                        result = new PistonCodeRunner.Run(false, review.text(), PistonCodeRunner.Outcome.CHECK_FAILED);
                } else result = checkSubmission(lang, console, () -> verifier.run(lang, source, testSource, goal));
            }
        } else result = checkSubmission(lang, console, () -> verifier.run(lang, source, testSource, goal));
        long testsNs = System.nanoTime() - testsStarted;
        long waitStarted = System.nanoTime();
        var timedConsole = console.join();
        long consoleWaitNs = System.nanoTime() - waitStarted;
        if (lang == Language.JAVA && timedConsole.console() != null
                && PistonCodeRunner.TIME_LIMIT.equals(timedConsole.console().error())
                && !PistonCodeRunner.TIME_LIMIT.equals(result.output())) {
            timedConsole = consoleAsync(lang, source).join();
            consoleWaitNs = System.nanoTime() - waitStarted;
        }
        var consoleRun = timedConsole.console();
        result = CheckFeedback.crashFirst(result, lang, consoleRun);
        var mismatch = outputMismatch(result, goal, cases.isEmpty(), consoleRun);
        String reviewJson = review == null ? null : jsonText(review.view());
        // The sandbox itself failed (Piston/isolate crash, service down): not the student's mistake, so no attempt is recorded.
        if (result.outcome() == PistonCodeRunner.Outcome.UNAVAILABLE) {
            if (PistonCodeRunner.TIME_LIMIT.equals(result.output()))
                return ResponseEntity.status(503).body(Map.of("error", "RUNNER_UNAVAILABLE", "message",
                        translations.text("Проверка Java дважды превысила лимит времени. Попытка не засчитана. Повтори отправку чуть позже.", "system-error", List.of())));
            log.warn("Attempt on task {} ({}) not checked: the sandbox failed: {}", task, lang, result.output());
            return ResponseEntity.status(503).body(Map.of("error", "RUNNER_UNAVAILABLE", "message", translations.text("Проверка не удалась из-за сбоя песочницы — это не ошибка в решении. Отправь решение ещё раз: попытка не засчитана.", "system-error", List.of()), "runner", runner(lang)));
        }
        log.info("Attempt on task {} ({}): passed={} grader={} in {} ms", task, lang, result.passed(), grader, testsNs / 1_000_000);
        final var finalResult = result;
        final long finalConsoleWait = consoleWaitNs;
        final var finalConsole = timedConsole;
        final String finalGrader = grader;
        long submissionId = tx.execute(status -> {
            // Submission, task credit and skill progress change together, so a crash can never leave credit without its submission.
            long id = db.queryForObject("insert into submissions(lesson_id,task_id,source_code,passed,runner_output,console_json,grader,review_json) values(?,?,?,?,?,?,?,?) returning id", Long.class, l.get("id"), task, source, finalResult.passed() ? 1 : 0, finalResult.output(), consoleJson(consoleRun), finalGrader, reviewJson);
            // A re-take's or a practice's task is credited (solved count, XP, the pair's points) but never moves the topic's iterations (TopicRetakes).
            if (finalResult.passed() && db.update("insert or ignore into successful_task_credit(user_id,task_id) values(?,?)", u, task) > 0 && !retakes.outsideIterations(((Number) l.get("id")).longValue(), task))
                for (var target : db.queryForList("select skill_code from task_target_skills where task_id=?", task))
                    credit(u, (String) target.get("skill_code"), ((Number) l.get("id")).longValue(), ((Number) l.get("number")).intValue(), task, id);
            if (finalResult.passed()) practices.solved(((Number) l.get("id")).longValue(), task);
            if (finalResult.passed()) TaskDrafts.solved(db, u, task);
            return id;
        });
        var response = ResponseEntity.ok(obj("id", submissionId, "attempt", CheckFeedback.attempts(db, u, task), "passed", result.passed(), "output", result.output(), "console", consoleRun == null ? null : consoleRun.view(),
                                             "grader", grader, "review", review == null ? null : review.view(), "mismatch", mismatch, "progress", progress(u, lang), "retake", retakeView(((Number) l.get("id")).longValue(), task), "practice", practiceView(((Number) l.get("id")).longValue(), task)));
        logCheckTiming(u, task, lang, testsNs, finalConsole, finalConsoleWait, System.nanoTime() - received);
        return response;
    }

    /**
     * One line per check in the backend log, with the request id that is already on every line of the request:
     * tests_ms — hidden checks from start to Piston's result; console_queue_ms — from scheduling the background console
     * run to its actual start; console_piston_ms — its Piston request; console_wait_ms — time the request spent in
     * join() waiting for the console; total_ms — from receiving the solution to sending the answer.
     */
    private void logCheckTiming(long student, long task, Language lang, long testsNs, TimedConsole console, long consoleWaitNs, long totalNs) {
        log.info("CHECK_TIMING request={} student={} task={} language={} tests_ms={} console_queue_ms={} console_piston_ms={} console_wait_ms={} total_ms={}",
                 org.slf4j.MDC.get("requestId"), student, task, lang, ms(testsNs), ms(console.queueNs()), ms(console.pistonNs()), ms(consoleWaitNs), ms(totalNs));
    }

    /**
     * «Запустить»: runs the student's code as is and returns the console. It is not a submission — no attempt, no
     * credit, no progress — and is limited per student so the shared runner cannot be flooded.
     */
    @PostMapping("/run")
    public ResponseEntity<?> run(@RequestBody Map<String, Object> body, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long u = learner(r);
        Language lang = Language.parse(language);
        if (!(body.get("sourceCode") instanceof String source) || source.isBlank())
            throw bad("EMPTY_SOURCE", "Напиши код, чтобы его запустить");
        if (source.length() > SOURCE_LIMIT) throw bad("SOURCE_TOO_LONG", "Код длиннее " + SOURCE_LIMIT + " символов");
        touch(u, lang);
        if (!codeRunner.status(lang).available())
            return ResponseEntity.status(503).body(Map.of("error", "RUNNER_UNAVAILABLE", "message", translations.text("Запуск " + lang.title + " сейчас недоступен", "system-error", List.of()), "runner", runner(lang)));
        long retryAfter = runLimiter.retryAfterSeconds(u);
        if (retryAfter > 0) {
            log.info("Console run rejected by rate limit");
            return ResponseEntity.status(429).header("Retry-After", String.valueOf(retryAfter)).body(Map.of("error", "RUN_RATE_LIMITED", "message", translations.text("Слишком много запусков подряд. Подожди " + retryAfter + " с.", "system-error", List.of())));
        }
        String stdin = body.get("stdin") instanceof String in ? in : "";
        if (stdin.length() > 10_000) throw bad("STDIN_TOO_LONG", "Входные данные длиннее 10 000 символов");
        long started = System.nanoTime();
        var console = codeRunner.console(lang, source, stdin);
        log.info("Console run ({}): {} in {} ms", lang, console.status(), (System.nanoTime() - started) / 1_000_000);
        return ResponseEntity.ok(Map.of("console", console.view()));
    }

    private PistonCodeRunner.Run checkSubmission(Language lang, java.util.concurrent.CompletableFuture<TimedConsole> console,
                                                 java.util.function.Supplier<PistonCodeRunner.Run> check) {
        var result = check.get();
        if (lang != Language.JAVA || !PistonCodeRunner.TIME_LIMIT.equals(result.output())) return result;
        console.join();
        log.info("Retrying Java check once after the parallel console run finished");
        return check.get();
    }

    /**
     * The console run goes alongside the check (two Piston jobs at once), so the student does not wait twice.
     */
    private java.util.concurrent.CompletableFuture<TimedConsole> consoleAsync(Language lang, String source) {
        var context = LogContext.capture();
        long queued = System.nanoTime();
        return java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            long started = System.nanoTime();
            var own = org.slf4j.MDC.getCopyOfContextMap();
            org.slf4j.MDC.setContextMap(context);
            PistonCodeRunner.Console console = null;
            try {
                console = codeRunner.console(lang, source);
            } catch (RuntimeException e) {
                log.warn("Console run failed: {}", e.toString());
            } finally {
                if (own == null) org.slf4j.MDC.clear();
                else org.slf4j.MDC.setContextMap(own);
            }
            return new TimedConsole(console, started - queued, System.nanoTime() - started);
        }, consoleRuns);
    }

    private List<TestCases.Case> taskCases(long task) {
        return db.query("select ordinal,input,expected,is_public from task_cases where task_id=? order by ordinal", (rs, i) -> new TestCases.Case(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4) == 1), task);
    }

    /**
     * The LLM's answer to «was the answer calculated?», or null when it cannot be asked now — then the syntax tree decides.
     */
    private SolutionReview calculationReview(long u, Language lang, Map<String, Object> task, String source, TaskGoal goal) {
        if (!tutor.status(u).available() || !llmSettings.reviewAllowed(u)) return null;
        try {
            String numbers = String.join(", ", goal.operands().stream().map(n -> n.stripTrailingZeros().toPlainString()).toList());
            var verdict = contentGenerator.checkCalculation(u, new ReviewRequest(lang, (String) task.get("skill_code"), (String) task.get("title"), (String) task.get("statement"), source, goal.operation(), numbers));
            db.update("update llm_calls set outcome=? where id=(select max(id) from llm_calls where user_id=? and purpose='REVIEW' and status='OK' and outcome is null)", verdict.accepted() ? "ACCEPTED" : "REJECTED", u);
            return verdict;
        } catch (LlmUnavailableException e) {
            log.warn("Calculation check by the LLM failed, the syntax tree decides: {}", e.getMessage());
            return null;
        }
    }

    private String consoleJson(PistonCodeRunner.Console console) {
        try {
            return console == null ? null : new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(console.view());
        } catch (Exception e) {
            return null;
        }
    }

    private Object consoleView(Object stored) {
        try {
            return stored == null ? null : new com.fasterxml.jackson.databind.ObjectMapper().readValue((String) stored, Map.class);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * session: the student's own pace to the session in their session course (ProgressAnalytics), otherwise null.
     */
    @GetMapping("/progress")
    public Map<String, Object> progress(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long u = uid(r);
        Language lang = Language.parse(language);
        return obj("language", lang.name(), "acceleratedMode", accelerated.enabled(u, lang.name()), "skills", progress(u, lang), "solvedTasks", count("select count(*) from successful_task_credit c join tasks t on t.id=c.task_id where c.user_id=? and t.language=?", u, lang.name()), "hardSolved", count("select count(*) from successful_task_credit c join tasks t on t.id=c.task_id where c.user_id=? and t.language=? and t.mode='HARD'", u, lang.name()), "activity", db.queryForList("select s.created_at from submissions s join lessons l on l.id=s.lesson_id where l.user_id=? and l.language=? and s.passed=1 and s.created_at>=datetime('now','-90 days') order by s.id", String.class, u, lang.name()), "session", "STUDENT".equals(user(r).get("role")) ? analytics.studentSession(u, lang, analytics.now()) : null, "retakes", retakes.history(u, lang), "attestationPractice", practices.offer(u, lang));
    }

    @GetMapping("/chat")
    public Map<String, Object> chat(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        var l = active(uid(r), Language.parse(language));
        return Map.of("messages", l == null ? List.of() : db.queryForList("select id,role,content,created_at as createdAt from chat_messages where lesson_id=? order by id", l.get("id")), "llm", llm(uid(r), Language.parse(language)), "quota", llmSettings.chatQuota(uid(r)).view());
    }

    @PostMapping("/chat")
    public ResponseEntity<?> sendChat(@RequestBody Map<String, Object> body, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        long u = learner(r);
        Language lang = Language.parse(language);
        var l = active(u, lang);
        if (l == null) throw bad("NO_ACTIVE_LESSON", "Сначала начни урок");
        touch(u, lang);
        if (practices.timerRunning(((Number) l.get("id")).longValue()))
            throw bad("PRACTICE_RUNNING", "Идёт тренировочная аттестация — помощник откроется, когда выйдет время");
        String question = (String) body.get("content");
        String editorSource = (String) body.get("sourceCode");
        String consoleOutput = body.get("consoleOutput") instanceof String text && !text.isBlank() ? text : null;
        Object requestedTask = body.get("taskId");
        Long solvedTask = null;
        var current = unsolvedTask(l);
        if (editorSource != null || requestedTask != null) {
            if (editorSource == null || requestedTask == null)
                throw bad("INVALID_CHAT_CONTEXT", "Для кода нужны taskId и sourceCode");
            if (editorSource.length() > 16_000)
                throw bad("EDITOR_SOURCE_TOO_LONG", "Код в редакторе длиннее 16 000 символов");
            long requestedTaskId;
            try {
                requestedTaskId = requestedTask instanceof Number n ? n.longValue() : Long.parseLong((String) requestedTask);
            } catch (RuntimeException e) {
                throw bad("INVALID_CHAT_CONTEXT", "taskId должен быть числом");
            }
            // Until «Следующая задача» the student may ask about the task just solved: how the solution works, why it passed.
            if (current == null && Long.valueOf(requestedTaskId).equals(lastSolvedTask(l))) solvedTask = requestedTaskId;
            else if (current == null || requestedTaskId != ((Number) current.get("id")).longValue())
                throw bad("CHAT_TASK_MISMATCH", "Код относится не к текущей задаче урока");
        }
        var chatState = chatStatus(u, lang);
        if ("DISABLED_IN_HARD_MODE".equals(chatState.reason()))
            return ResponseEntity.status(503).body(Map.of("error", "LLM_UNAVAILABLE", "message", translations.text("В hard mode помощник отключён — разбирайся сам", "system-error", List.of()), "llm", chatState.asMap()));
        var quota = llmSettings.chatQuota(u);
        if (!quota.allowed()) {
            log.info("Chat message of student {} rejected by rate limit (interval {} s, wait {} s, day {}/{})", u, quota.intervalSeconds(), quota.retryAfterSeconds(), quota.dayUsed(), quota.dayLimit());
            return ResponseEntity.status(429).header("Retry-After", String.valueOf(quota.retryAfterSeconds())).body(Map.of("error", "LLM_RATE_LIMITED", "message", translations.text(rateLimitMessage(quota), "system-error", List.of()), "quota", quota.view()));
        }
        Long chatTask = solvedTask != null ? solvedTask : current == null ? null : ((Number) current.get("id")).longValue();
        db.update("insert into chat_messages(lesson_id,role,content,task_id) values(?,?,?,?)", l.get("id"), "STUDENT", question, chatTask);
        try {
            String answer = tutor.reply(u, tutorContext(lang, l, solvedTask, editorSource, consoleOutput), question);
            touch(u, lang);
            long id = db.queryForObject("insert into chat_messages(lesson_id,role,content,task_id) values(?,?,?,?) returning id", Long.class, l.get("id"), "ASSISTANT", answer, chatTask);
            return ResponseEntity.ok(Map.of("message", Map.of("id", id, "role", "ASSISTANT", "content", answer, "createdAt", Instant.now().toString()), "llm", llm(u), "quota", llmSettings.chatQuota(u).view()));
        } catch (LlmUnavailableException e) {
            return ResponseEntity.status(503).body(Map.of("error", "LLM_UNAVAILABLE", "message", e.getMessage(), "llm", llm(u)));
        }
    }

    @PostMapping("/admin/students")
    public Map<String, Object> createStudent(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        if (!(b.get("login") instanceof String) || !(b.get("password") instanceof String password) || !(b.get("displayName") instanceof String))
            throw bad("INVALID_STUDENT", "Нужны login, password, displayName");
        String login = validLogin((String) b.get("login"), null), name = validName((String) b.get("displayName")), group = group(b.get("group"));
        boolean enabled = !Boolean.FALSE.equals(b.get("llmEnabled"));
        validatePassword(password);
        db.update("insert into users(login,password_hash,role,display_name,llm_enabled,group_name,hard_mode_allowed) values(?,?,?,?,?,?,1)", login, passwords.encode(password), "STUDENT", name, enabled ? 1 : 0, group);
        var created = participantFlag(db.queryForMap("select id,login,role,display_name as displayName,llm_enabled as llmEnabled,group_name as \"group\",session_participant as sessionParticipant from users where login=?", login));
        LogContext.student(created.get("id"), login);
        log.info("Created student account login={} group={}", login, group == null ? "—" : group);
        return created;
    }

    /**
     * Changes a student's login, name, group and session participation; only the fields present in the body. A new login
     * works from the next sign-in, open sessions stay valid (they belong to the account, not to the login). An empty group
     * removes it. sessionParticipant=false leaves the student out of the progress analytics' group statistics and forecasts.
     */
    @PatchMapping("/admin/students/{id}")
    public Map<String, Object> updateStudent(@PathVariable long id, @RequestBody Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var rows = db.queryForList("select login,display_name,group_name,session_participant from users where id=? and role='STUDENT'", id);
        if (rows.isEmpty()) throw bad("STUDENT_NOT_FOUND", "Студент не найден");
        var before = rows.getFirst();
        String login = (String) before.get("login"), name = (String) before.get("display_name"), group = (String) before.get("group_name");
        boolean wasParticipant = ((Number) before.get("session_participant")).intValue() == 1, participant = wasParticipant;
        if (b.containsKey("login")) login = validLogin(b.get("login") instanceof String v ? v : null, id);
        if (b.containsKey("displayName")) name = validName(b.get("displayName") instanceof String v ? v : null);
        if (b.containsKey("group")) group = group(b.get("group"));
        if (b.containsKey("sessionParticipant")) {
            if (!(b.get("sessionParticipant") instanceof Boolean v))
                throw bad("INVALID_SESSION_PARTICIPANT", "sessionParticipant должен быть true или false");
            participant = v;
        }
        db.update("update users set login=?,display_name=?,group_name=?,session_participant=? where id=?", login, name, group, participant ? 1 : 0, id);
        var changes = new ArrayList<String>();
        if (!login.equals(before.get("login"))) changes.add("login " + before.get("login") + " → " + login);
        if (!name.equals(before.get("display_name")))
            changes.add("name «" + before.get("display_name") + "» → «" + name + "»");
        if (!Objects.equals(group, before.get("group_name")))
            changes.add("group " + (before.get("group_name") == null ? "—" : before.get("group_name")) + " → " + (group == null ? "—" : group));
        if (participant != wasParticipant)
            changes.add("session participant " + (wasParticipant ? "yes" : "no") + " → " + (participant ? "yes" : "no"));
        if (!changes.isEmpty()) log.info("Student {} updated by admin {}: {}", id, uid(r), String.join(", ", changes));
        return participantFlag(db.queryForMap("select id,login,role,display_name as displayName,llm_enabled as llmEnabled,group_name as \"group\",session_participant as sessionParticipant from users where id=?", id));
    }

    /**
     * Renames a group for all its students; renaming into an existing group merges them, an empty name removes the group.
     */
    @PostMapping("/admin/groups/rename")
    public Map<String, Object> renameGroup(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        if (!(b.get("from") instanceof String from) || count("select count(*) from users where role='STUDENT' and group_name=?", from) == 0)
            throw bad("GROUP_NOT_FOUND", "Группа не найдена");
        String to = group(b.get("to"), from);
        int moved = db.update("update users set group_name=? where role='STUDENT' and group_name=?", to, from);
        // The schedule follows the group (V56); a removed group leaves its slots, a slot left without groups goes.
        if (to != null) db.update("update or ignore schedule_slot_groups set group_name=? where group_name=?", to, from);
        db.update("delete from schedule_slot_groups where group_name=?", from);
        db.update("delete from schedule_slots where not exists(select 1 from schedule_slot_groups g where g.slot_id=schedule_slots.id)");
        // The group's history follows a rename too (pairs, their journal, board tests): otherwise the old pairs are
        // listed under a group that no longer exists and the renamed group's journal is empty. A removed group keeps its history.
        if (to != null) {
            var pairs = db.queryForList("select pair_id from pair_groups where group_name=?", Long.class, from);
            db.update("update or ignore pair_groups set group_name=? where group_name=?", to, from);
            db.update("delete from pair_groups where group_name=?", from);
            for (long pair : pairs)
                db.update("update pairs set group_name=(select group_concat(group_name, ', ') from (select group_name from pair_groups where pair_id=? order by group_name)) where id=?", pair, pair);
            db.update("update pairs set group_name=? where group_name=?", to, from);
            db.update("update pair_results set group_name=? where group_name=?", to, from);
            db.update("update board_tests set group_name=? where group_name=?", to, from);
        }
        log.info("Group «{}» renamed to «{}» by admin {}: {} student(s)", from, to == null ? "—" : to, uid(r), moved);
        return obj("group", to, "students", moved);
    }

    private String validLogin(String value, Long self) {
        String login = value == null ? "" : value.strip();
        if (login.isEmpty()) throw bad("INVALID_LOGIN", "Логин не может быть пустым");
        if (login.length() > LOGIN_MAX) throw bad("INVALID_LOGIN", "Логин длиннее " + LOGIN_MAX + " символов");
        if (login.chars().anyMatch(Character::isWhitespace)) throw bad("INVALID_LOGIN", "В логине не должно быть пробелов");
        if (count("select count(*) from users where lower(login)=lower(?) and id<>?", login, self == null ? -1 : self) > 0)
            throw bad("LOGIN_TAKEN", "Логин «" + login + "» уже занят");
        return login;
    }

    private String validName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) throw bad("INVALID_NAME", "Имя не может быть пустым");
        if (name.length() > NAME_MAX) throw bad("INVALID_NAME", "Имя длиннее " + NAME_MAX + " символов");
        return name;
    }

    private String group(Object value) {
        return group(value, null);
    }

    /**
     * A group name as stored: trimmed, inner spaces collapsed, empty means no group. A name that differs from an
     * existing group only in letter case or spacing becomes that group, so «ивт-1» and «ИВТ-1» do not split a group.
     */
    private String group(Object value, String ignoring) {
        if (value != null && !(value instanceof String)) throw bad("INVALID_GROUP", "Группа должна быть строкой");
        String name = value == null ? "" : ((String) value).strip().replaceAll("\\s+", " ");
        if (name.isEmpty()) return null;
        if (name.length() > GROUP_MAX) throw bad("INVALID_GROUP", "Название группы длиннее " + GROUP_MAX + " символов");
        String key = name.toLowerCase(Locale.ROOT);
        for (String existing : db.queryForList("select distinct group_name from users where role='STUDENT' and group_name is not null", String.class))
            if (!existing.equals(ignoring) && existing.toLowerCase(Locale.ROOT).equals(key)) return existing;
        return name;
    }

    /**
     * Students with their open lessons, so the teacher sees at a glance who is studying right now.
     */
    @GetMapping("/admin/students")
    public Map<String, Object> students(HttpServletRequest r) {
        admin(r);
        var students = db.queryForList("select id,login,display_name as displayName,llm_enabled as llmEnabled,group_name as \"group\",created_at as createdAt,hard_mode_allowed as hardModeAllowed,hard_mode_on as hardModeOn,session_participant as sessionParticipant from users where role='STUDENT' order by id");
        var open = db.queryForList("select user_id,language,coalesce(language_lesson_number,lesson_number) as number,started_at as startedAt from lessons where finished_at is null order by started_at");
        for (var student : students) {
            var mine = new ArrayList<Map<String, Object>>();
            for (var lesson : open)
                if (lesson.get("user_id").equals(student.get("id")))
                    mine.add(Map.of("language", lesson.get("language"), "number", lesson.get("number"), "startedAt", lesson.get("startedAt")));
            student.put("activeLessons", mine);
            participantFlag(student);
        }
        return Map.of("students", students);
    }

    /**
     * The teacher's «Прогресс» of a course: a line per day for every student (skills, skills with the diagnostic, solved
     * tasks, XP), the period's numbers, the forecast to the session and flags. Defaults: the last 30 days up to today (UTC).
     */
    @GetMapping("/admin/progress")
    public Map<String, Object> courseProgress(@RequestParam(name = "language", required = false) String language, @RequestParam(name = "from", required = false) String from, @RequestParam(name = "to", required = false) String to, HttpServletRequest r) {
        admin(r);
        Language lang = Language.parse(language);
        Instant now = analytics.now();
        LocalDate end = to == null || to.isBlank() ? ProgressAnalytics.day(now) : periodDay(to), start = from == null || from.isBlank() ? end.minusDays(29) : periodDay(from);
        if (start.isAfter(end)) throw bad("INVALID_PERIOD", "Начало периода позже его конца");
        return analytics.course(lang, start, end, now);
    }

    private LocalDate periodDay(String text) {
        try {
            return LocalDate.parse(text.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw bad("INVALID_PERIOD", "Дата периода — в виде ГГГГ-ММ-ДД");
        }
    }

    /**
     * The date of the session the forecasts aim at; one for the whole course platform.
     */
    @GetMapping("/admin/session")
    public Map<String, Object> sessionDate(HttpServletRequest r) {
        admin(r);
        var date = analytics.sessionDate();
        return obj("date", date == null ? null : date.toString());
    }

    /**
     * Sets the session date ({"date":"YYYY-MM-DD"}) or removes it ({"date":null}).
     */
    @PutMapping("/admin/session")
    public Map<String, Object> updateSessionDate(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        LocalDate date = null;
        if (!b.containsKey("date") || b.get("date") != null && !(b.get("date") instanceof String))
            throw bad("INVALID_SESSION_DATE", "Дата сессии — строка ГГГГ-ММ-ДД или null");
        if (b.get("date") instanceof String text) try {
            date = LocalDate.parse(text.strip());
        } catch (java.time.format.DateTimeParseException e) {
            throw bad("INVALID_SESSION_DATE", "Дата сессии — строка ГГГГ-ММ-ДД или null");
        }
        var before = analytics.sessionDate();
        analytics.setSessionDate(date);
        if (!Objects.equals(before, date))
            log.info("Session date changed by admin {}: {} → {}", uid(r), before == null ? "—" : before, date == null ? "—" : date);
        return obj("date", date == null ? null : date.toString());
    }

    /**
     * «Работа на паре»: teacher-only analytics of a class period (PairWork; rules in README «Работа на паре»).
     */
    @GetMapping("/admin/pairs/course")
    public Map<String, Object> pairCourse(@RequestParam(name = "group", required = false) String group, HttpServletRequest r) {
        admin(r);
        return pairWork.course(group);
    }

    @PostMapping("/admin/pairs/preview")
    public Map<String, Object> previewPair(@RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return pairWork.preview(b);
    }

    @PostMapping("/admin/pairs")
    @Transactional
    public Map<String, Object> savePair(@RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var pair = pairWork.save(b, uid(r));
        log.info("Pair {} of group {} ({}) saved by admin {}", pair.get("id"), pair.get("group"), pair.get("language"), uid(r));
        return pair;
    }

    @GetMapping("/admin/pairs")
    public Map<String, Object> pairs(@RequestParam(name = "group", required = false) String group, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        admin(r);
        return pairWork.list(group, language);
    }

    @GetMapping("/admin/pairs/journal")
    public Map<String, Object> pairJournal(@RequestParam(name = "group", required = false) String group, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        admin(r);
        return pairWork.journal(group, language);
    }

    @GetMapping("/admin/pairs/{id}")
    public Map<String, Object> pair(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return pairWork.pair(id);
    }

    @PostMapping("/admin/pairs/{id}/recalculate")
    @Transactional
    public Map<String, Object> recalculatePair(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var pair = pairWork.recalculate(id);
        log.info("Pair {} recalculated by admin {}", id, uid(r));
        return pair;
    }

    @DeleteMapping("/admin/pairs/{id}")
    @Transactional
    public Map<String, Object> deletePair(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var result = pairWork.delete(id);
        log.info("Pair {} deleted by admin {}", id, uid(r));
        return result;
    }

    @GetMapping("/admin/pairs/{id}/wheel")
    public Map<String, Object> pairWheel(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return wheel.wheel(id);
    }

    @GetMapping("/admin/pairs/{id}/wheel/outsiders")
    public Map<String, Object> pairWheelOutsiders(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return wheel.outsiders(id);
    }

    @PostMapping("/admin/pairs/{id}/wheel/runs")
    @Transactional
    public Map<String, Object> startDraw(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var run = wheel.start(id, b, uid(r));
        log.info("Draw {} of pair {} started by admin {}", ((Map<?, ?>) run.get("run")).get("id"), id, uid(r));
        return run;
    }

    @PostMapping("/admin/pairs/{id}/wheel/runs/{runId}/step")
    @Transactional
    public Map<String, Object> drawStep(@PathVariable long id, @PathVariable long runId, HttpServletRequest r) {
        admin(r);
        var step = wheel.step(id, runId);
        log.info("Draw {} of pair {}: {} won {}", runId, id, step.get("pick"), step.get("won"));
        return step;
    }

    @PostMapping("/admin/pairs/{id}/wheel/runs/{runId}/absent")
    @Transactional
    public Map<String, Object> drawAbsent(@PathVariable long id, @PathVariable long runId, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var run = wheel.absent(id, runId, b);
        log.info("Draw {} of pair {}: winner {} marked absent by admin {}", runId, id, b.get("userId"), uid(r));
        return run;
    }

    @DeleteMapping("/admin/pairs/{id}/wheel/runs/{runId}")
    @Transactional
    public Map<String, Object> deleteDraw(@PathVariable long id, @PathVariable long runId, HttpServletRequest r) {
        admin(r);
        var result = wheel.delete(id, runId);
        log.info("Draw {} of pair {} deleted by admin {}", runId, id, uid(r));
        return result;
    }

    @GetMapping("/admin/draw/settings")
    public Map<String, Object> drawSettings(HttpServletRequest r) {
        admin(r);
        return wheel.settings();
    }

    @PutMapping("/admin/draw/settings")
    @Transactional
    public Map<String, Object> saveDrawSettings(@RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var s = wheel.saveSettings(b);
        log.info("Draw settings saved by admin {}: {}", uid(r), s);
        return s;
    }

    /**
     * «К доске»: the teacher calls a student, the student takes a timed test of the chosen items on the classroom PC, the teacher
     * grades it with the LLM's proposal (BoardTests; rules in README «К доске»). Not @Transactional: checks call Piston.
     */
    @GetMapping("/board/current")
    public Map<String, Object> boardCurrent(HttpServletRequest r) {
        return boardTests.current(student(r), boardDevice(r));
    }

    @PostMapping("/board/tests/{id}/start")
    public Map<String, Object> startBoardTest(@PathVariable long id, HttpServletRequest r) {
        return boardTests.start(student(r), id, boardDevice(r));
    }

    @PutMapping("/board/tests/{id}/answers")
    public Map<String, Object> saveBoardAnswers(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        return boardTests.saveAnswers(student(r), id, b, boardDevice(r));
    }

    /**
     * «Запустить» during the test: the same limits and answers as /run; the run is recorded in the test.
     */
    @PostMapping("/board/tests/{id}/run")
    public ResponseEntity<?> runBoardTest(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        return runBoardTest(student(r), id, b, boardDevice(r));
    }

    /**
     * u: the test's student (rate limit per student); device: the browser's token, or the station's (BoardTests.stationDevice).
     */
    private ResponseEntity<?> runBoardTest(long u, long id, Map<String, Object> b, String device) {
        if (b == null || !(b.get("code") instanceof String source) || source.isBlank())
            throw bad("EMPTY_SOURCE", "Напиши код, чтобы его запустить");
        if (source.length() > SOURCE_LIMIT) throw bad("SOURCE_TOO_LONG", "Код длиннее " + SOURCE_LIMIT + " символов");
        var lang = db.queryForList("select language from board_tests where id=? and user_id=?", String.class, id, u);
        if (lang.isEmpty()) throw new NotFoundError("BOARD_TEST_NOT_FOUND", "Тест не найден");
        Language language = Language.of(lang.getFirst());
        if (!codeRunner.status(language).available())
            return ResponseEntity.status(503).body(Map.of("error", "RUNNER_UNAVAILABLE", "message", translations.text("Запуск " + language.title + " сейчас недоступен", "system-error", List.of()), "runner", runner(language)));
        long retryAfter = runLimiter.retryAfterSeconds(u);
        if (retryAfter > 0)
            return ResponseEntity.status(429).header("Retry-After", String.valueOf(retryAfter)).body(Map.of("error", "RUN_RATE_LIMITED", "message", translations.text("Слишком много запусков подряд. Подожди " + retryAfter + " с.", "system-error", List.of())));
        String stdin = b.get("stdin") instanceof String in ? in : "";
        if (stdin.length() > 10_000) throw bad("STDIN_TOO_LONG", "Входные данные длиннее 10 000 символов");
        return ResponseEntity.ok(boardTests.run(u, id, b.get("item"), source, device, b.get("revision"), stdin));
    }

    @PostMapping("/board/tests/{id}/finish")
    public Map<String, Object> finishBoardTest(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        return boardTests.finish(student(r), id, b, boardDevice(r));
    }

    @GetMapping("/board/grades")
    public Map<String, Object> boardGrades(@RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        return boardTests.studentGrades(student(r), Language.parse(language));
    }

    @GetMapping("/admin/board")
    public Map<String, Object> board(@RequestParam(name = "group", required = false) String group, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        admin(r);
        return boardTests.overview(group, language);
    }

    @GetMapping("/admin/board/bank")
    public BoardTaskBank.Page boardBank(@RequestParam String language, @RequestParam(defaultValue = "") String query, @RequestParam(defaultValue = "0") int offset, HttpServletRequest r) {
        admin(r);
        return BoardTaskBank.search(db, Language.parse(language), query, offset);
    }

    @GetMapping("/admin/board/topics")
    public Map<String, Object> boardTopics(@RequestParam String group, @RequestParam String language, @RequestParam(required = false) String date, HttpServletRequest r) {
        admin(r);
        return boardTests.topicOptions(group, language, date);
    }

    @PostMapping("/admin/board/call")
    public Map<String, Object> callToBoard(@RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return boardTests.call(uid(r), b);
    }

    @GetMapping("/admin/board/journal")
    public Map<String, Object> boardJournal(@RequestParam(name = "group", required = false) String group, @RequestParam(name = "language", required = false) String language, HttpServletRequest r) {
        admin(r);
        return boardTests.journal(group, language);
    }

    @GetMapping("/admin/board/tests/{id}")
    public Map<String, Object> boardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.test(id);
    }

    @PostMapping("/admin/board/tests/{id}/cancel")
    public Map<String, Object> cancelBoardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.cancel(id);
    }

    @PostMapping("/admin/board/tests/{id}/recall")
    public Map<String, Object> recallToBoard(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.recall(uid(r), id);
    }

    @PostMapping("/admin/board/tests/{id}/pause")
    public Map<String, Object> pauseBoardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.pause(id, true);
    }

    @PostMapping("/admin/board/tests/{id}/resume")
    public Map<String, Object> resumeBoardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.pause(id, false);
    }

    @PostMapping("/admin/board/tests/{id}/release")
    public Map<String, Object> releaseBoardDevice(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.releaseDevice(id);
    }

    @PostMapping("/admin/board/tests/{id}/extend")
    public Map<String, Object> extendBoardTest(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return boardTests.extend(id, b);
    }

    @PostMapping("/admin/board/tests/{id}/finish")
    public Map<String, Object> finishBoardTestNow(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.finishNow(id);
    }

    @PatchMapping("/admin/board/tests/{id}")
    public Map<String, Object> gradeBoardTest(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        var test = boardTests.grade(id, b);
        log.info("Board test {} graded by admin {}: {}", id, uid(r), test.get("finalGrade"));
        return test;
    }

    @PostMapping("/admin/board/tests/{id}/items/{key}/accept")
    public Map<String, Object> acceptBoardItem(@PathVariable long id, @PathVariable String key, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        boolean accepted = b == null || !Boolean.FALSE.equals(b.get("accepted"));
        log.info("Board test {}: admin {} sets item {} accepted={}", id, uid(r), key, accepted);
        return boardTests.accept(id, key, accepted);
    }

    @PostMapping("/admin/board/tests/{id}/comment-draft")
    public Map<String, Object> boardCommentDraft(@PathVariable long id, @RequestBody Map<String, Object> body, HttpServletRequest r) {
        admin(r);
        return Map.of("comment", boardTests.commentDraft(id, body.get("wish") instanceof String s ? s : null));
    }

    @PostMapping("/admin/board/tests/{id}/assess")
    public Map<String, Object> assessBoardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return boardTests.reassess(id);
    }

    @PatchMapping("/admin/board/tests/{id}/call")
    public Map<String, Object> editBoardCall(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return boardTests.editCall(id, b);
    }

    @PostMapping("/admin/board/tests/{id}/items")
    public Map<String, Object> addBoardItem(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return boardTests.addItem(id, b);
    }

    @PostMapping("/admin/board/tests/{id}/items/{kind}/replace")
    public Map<String, Object> replaceBoardItem(@PathVariable long id, @PathVariable String kind, HttpServletRequest r) {
        admin(r);
        return boardTests.replaceItem(id, kind);
    }

    @PostMapping("/admin/board/tests/{id}/items/{key}/remove")
    public Map<String, Object> removeBoardItem(@PathVariable long id, @PathVariable String key, HttpServletRequest r) {
        admin(r);
        return boardTests.removeItem(id, key);
    }

    @GetMapping("/admin/board/settings")
    public Map<String, Object> boardSettings(HttpServletRequest r) {
        admin(r);
        return boardTests.settings();
    }

    @PutMapping("/admin/board/settings")
    public Map<String, Object> saveBoardSettings(@RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        admin(r);
        return boardTests.saveSettings(uid(r), b);
    }

    /**
     * «Компьютер у доски» (BoardStations): the teacher makes this browser tab a station; the student starts his test there without signing in.
     */
    @PostMapping("/admin/board/stations")
    public Map<String, Object> createBoardStation(HttpServletRequest r) {
        admin(r);
        return boardStations.create(uid(r));
    }

    @GetMapping("/admin/board/stations")
    public Map<String, Object> boardStations(HttpServletRequest r) {
        admin(r);
        return boardStations.list();
    }

    @DeleteMapping("/admin/board/stations/{id}")
    public Map<String, Object> revokeBoardStation(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var result = boardStations.revoke(id);
        log.info("Board station {} revoked by admin {}", id, uid(r));
        return result;
    }

    /**
     * /api/station/**: authenticated by the station token (AuthFilter), request attribute «station» = {id, name}.
     */
    @DeleteMapping("/station")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void leaveBoardStation(HttpServletRequest r) {
        boardStations.leave(station(r));
    }

    @GetMapping("/station/current")
    @SuppressWarnings("unchecked")
    public Map<String, Object> stationCurrent(HttpServletRequest r) {
        return boardTests.stationCurrent((Map<String, Object>) r.getAttribute("station"));
    }

    @PostMapping("/station/tests/{id}/start")
    public Map<String, Object> stationStart(@PathVariable long id, HttpServletRequest r) {
        return boardTests.stationStart(station(r), id);
    }

    @PutMapping("/station/tests/{id}/answers")
    public Map<String, Object> stationAnswers(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        return boardTests.stationAnswers(station(r), id, b);
    }

    @PostMapping("/station/tests/{id}/run")
    public ResponseEntity<?> stationRun(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        long s = station(r);
        return runBoardTest(boardTests.stationUser(s, id), id, b, BoardTests.stationDevice(s));
    }

    @PostMapping("/station/tests/{id}/finish")
    public Map<String, Object> stationFinish(@PathVariable long id, @RequestBody(required = false) Map<String, Object> b, HttpServletRequest r) {
        return boardTests.stationFinish(station(r), id, b);
    }

    @DeleteMapping("/admin/board/tests/{id}")
    public Map<String, Object> deleteBoardTest(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var result = boardTests.delete(id);
        log.info("Board test {} deleted by admin {}", id, uid(r));
        return result;
    }

    /**
     * Reasoning levels per purpose and LLM rate limits; options come from the model when the App Server can tell.
     */
    @GetMapping("/admin/llm/settings")
    public Map<String, Object> llmSettings(HttpServletRequest r) {
        admin(r);
        return settingsView();
    }

    @PutMapping("/admin/llm/settings")
    public Map<String, Object> updateLlmSettings(@RequestBody Map<String, Object> body, HttpServletRequest r) {
        admin(r);
        @SuppressWarnings("unchecked") Map<String, String> efforts = (Map<String, String>) body.get("reasoning");
        Map<String, Integer> limits = null;
        if (body.get("limits") instanceof Map<?, ?> raw) {
            limits = new LinkedHashMap<>();
            for (var e : raw.entrySet())
                limits.put((String) e.getKey(), e.getValue() instanceof Number n ? n.intValue() : null);
        }
        @SuppressWarnings("unchecked") Map<String, String> models = (Map<String, String>) body.get("models");
        Map<String, Boolean> logging = null;
        if (body.get("logging") instanceof Map<?, ?> raw) {
            logging = new LinkedHashMap<>();
            for (var e : raw.entrySet()) logging.put((String) e.getKey(), e.getValue() instanceof Boolean v ? v : null);
        }
        Boolean hardModeChat = body.get("hardModeChat") instanceof Boolean b ? b : null;
        var offered = offeredModels();
        var before = llmSettings.models();
        llmSettings.update(models, efforts, limits, logging, hardModeChat, offered.stream().map(ModelOption::id).collect(java.util.stream.Collectors.toSet()), id -> effortsOf(offered, id));
        log.info("LLM settings changed by admin {}: hardModeChat={} models={} (was {}) reasoning={} limits={} logging={}", uid(r), llmSettings.hardModeChat(), llmSettings.models(), before, llmSettings.efforts(), llmSettings.limits(), llmSettings.logging());
        return settingsView();
    }

    private List<String> effortOptions() {
        var fromModel = tutor.supportedReasoningEfforts();
        return fromModel == null || fromModel.isEmpty() ? LlmSettings.FALLBACK_EFFORTS : fromModel;
    }

    private Map<String, Object> settingsView() {
        var fromModel = tutor.supportedReasoningEfforts();
        var models = offeredModels();
        return obj("purposeModels", llmSettings.models(), "purposeModelDefaults", llmSettings.defaultModels(), "logging", llmSettings.logging(), "loggingDefaults", llmSettings.defaultLogging(),
                   "models", models.stream().map(ModelOption::view).toList(), "reasoning", llmSettings.efforts(), "reasoningDefaults", llmSettings.defaultEfforts(), "reasoningOptions", effortOptions(), "reasoningOptionsFromModel", fromModel != null && !fromModel.isEmpty(),
                   "limits", llmSettings.limits(), "limitDefaults", llmSettings.defaultLimits(), "usageLastHour", Map.of("tasks", llmSettings.tasksLastHour(), "explanations", llmSettings.explanationsLastHour(), "reviews", count("select count(*) from llm_calls where purpose='REVIEW' and created_at>=datetime('now','-1 hour')")),
                   "hardModeChat", llmSettings.hardModeChat(), "hardModeChatDefault", llmSettings.defaultHardModeChat());
    }

    /**
     * The App Server's own list, plus configured extra models it did not report (safe reasoning levels, marked as
     * unconfirmed), plus the current model so it is always visible.
     */
    private List<ModelOption> offeredModels() {
        var listed = tutor.availableModels() == null ? List.<ModelOption>of() : tutor.availableModels();
        var all = new ArrayList<>(listed);
        var extras = new ArrayList<>(llmSettings.extraModels());
        for (String current : llmSettings.models().values()) if (!extras.contains(current)) extras.add(current);
        for (String id : extras)
            if (all.stream().noneMatch(m -> m.id().equals(id)))
                all.add(new ModelOption(id, prettyModelName(id), "", LlmSettings.FALLBACK_EFFORTS, "medium", false));
        return all;
    }

    @PatchMapping("/admin/llm")
    public Map<String, Object> globalLlm(@RequestBody Map<String, Boolean> b, HttpServletRequest r) {
        admin(r);
        db.update("update app_settings set value=? where key='llm_enabled'", Boolean.TRUE.equals(b.get("enabled")) ? "true" : "false");
        return Map.of("enabled", Boolean.TRUE.equals(b.get("enabled")));
    }

    /**
     * Hard mode is open to every student who passed the course (V55); allowed=false forbids it to this student and switches it off.
     */
    @PatchMapping("/admin/students/{id}/hard-mode")
    public Map<String, Object> studentHardMode(@PathVariable long id, @RequestBody Map<String, Boolean> b, HttpServletRequest r) {
        admin(r);
        boolean allowed = Boolean.TRUE.equals(b.get("allowed"));
        if (db.update("update users set hard_mode_allowed=?, hard_mode_on=case when ? then hard_mode_on else 0 end where id=? and role='STUDENT'", allowed ? 1 : 0, allowed, id) == 0)
            throw bad("STUDENT_NOT_FOUND", "Студент не найден");
        log.info("Hard mode {} for student {} by admin {}", allowed ? "allowed" : "withdrawn", id, uid(r));
        return Map.of("id", id, "hardModeAllowed", allowed);
    }

    /**
     * The interface language of the signed-in user, student or teacher. A student's board tests and attestations come in it too (AuthFilter).
     */
    @PatchMapping("/me/locale")
    public Map<String, Object> myLocale(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        if (!(b.get("locale") instanceof String locale) || !Set.of("ru", "fr", "ar-SD").contains(locale))
            throw bad("LOCALE_UNKNOWN", "Такого языка интерфейса нет");
        db.update("update users set ui_locale=? where id=?", locale, user(r).get("id"));
        return Map.of("uiLocale", locale);
    }

    /**
     * The student's own switch. The current task of the open lesson follows the mode: a task of the other mode is taken out
     * of the lesson (its attempts stay in history) and the next one is chosen for the new mode; a redo the teacher asked for stays.
     */
    @PatchMapping("/me/hard-mode")
    public Map<String, Object> myHardMode(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        long u = student(r);
        boolean on = Boolean.TRUE.equals(b.get("enabled"));
        Language lang = Language.parse(b.get("language") instanceof String l ? l : null);
        int remaining = hardModeRemaining(u, lang);
        if (on && remaining > 0)
            throw bad("HARD_MODE_NOT_READY", "Hard mode откроется, когда по каждой теме курса " + lang.title + " будет пройдена хотя бы одна итерация. Осталось тем: " + remaining + ".");
        if (db.update("update users set hard_mode_on=? where id=? and hard_mode_allowed=1", on ? 1 : 0, u) == 0)
            throw bad("HARD_MODE_NOT_ALLOWED", "Преподаватель закрыл тебе hard mode");
        log.info("Hard mode switched {} ({})", on ? "on" : "off", lang);
        // The switch never waits for a task being prepared (an LLM call takes minutes): that request checks the mode before
        // it assigns anything. Otherwise the current task of the other mode is taken out here, under the lesson lock.
        boolean replaced = false;
        var lock = lessonLock(u + ":" + lang.name());
        if (lock.tryLock()) {
            try {
                replaced = replaceTaskOfOtherMode(u, lang);
            } finally {
                lock.unlock();
            }
        }
        return Map.of("hardModeOn", on, "hardModeCourses", hardModeCourses(u), "replacedTask", replaced);
    }

    private Map<String, Object> acceleratedCourses(long user) {
        var result = new LinkedHashMap<String, Object>();
        for (var lang : Language.values()) result.put(lang.name(), accelerated.enabled(user, lang.name()));
        return result;
    }

    @PatchMapping("/me/accelerated-mode")
    @Transactional
    public Map<String, Object> myAcceleratedMode(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        long user = student(request);
        Language lang = Language.parse(body.get("language") instanceof String l ? l : null);
        if (!(body.get("enabled") instanceof Boolean enabled)) throw bad("INVALID_MODE", "Укажите enabled: true или false");
        if (accelerated.enabled(user, lang.name()) == enabled) return obj("acceleratedMode", enabled, "user", viewUser(user(request)), "replacedTask", false);
        db.update("insert or ignore into student_languages(user_id,language) values(?,?)", user, lang.name());
        int initialized = db.queryForObject("select iteration_ledger_initialized from student_languages where user_id=? and language=?", Integer.class, user, lang.name());
        if (initialized == 0) accelerated.initialize(user, lang);
        db.update("update student_languages set accelerated_mode=? where user_id=? and language=?", enabled ? 1 : 0, user, lang.name());
        for (String skill : db.queryForList("select s.skill_code from student_skills s join skills k on k.code=s.skill_code where s.user_id=? and k.language=?", String.class, user, lang.name()))
            accelerated.project(user, skill, true);
        ProgressAnalytics.snapshotMode(db, user, lang);
        var lesson = active(user, lang);
        var task = lesson == null ? null : unsolvedTask(lesson);
        boolean replaced = false;
        if (task != null && !"HARD".equals(task.get("mode")) && !redo(user, task.get("id")) && !retakes.outsideIterations(((Number)lesson.get("id")).longValue(), ((Number)task.get("id")).longValue())
                && db.queryForObject("select exists(select 1 from task_target_skills ts join student_skills s on s.skill_code=ts.skill_code and s.user_id=? where ts.task_id=? and (s.mastered=1 or exists(select 1 from skill_iterations i where i.user_id=? and i.skill_code=s.skill_code and i.lesson_id=?)))", Integer.class, user, task.get("id"), user, lesson.get("id")) == 1)
            replaced = db.update("update lesson_tasks set replaced_at=? where lesson_id=? and task_id=? and replaced_at is null", Instant.now().toString(), lesson.get("id"), task.get("id")) > 0;
        return obj("acceleratedMode", enabled, "user", viewUser(user(request)), "replacedTask", replaced);
    }

    private java.util.concurrent.locks.ReentrantLock lessonLock(String key) {
        return lessonLocks.computeIfAbsent(key, k -> new java.util.concurrent.locks.ReentrantLock());
    }

    /**
     * Takes the current task out of the open lesson when its mode differs from the effective one; nextLocked then picks a task of the new mode.
     */
    private boolean replaceTaskOfOtherMode(long u, Language lang) {
        var lesson = active(u, lang);
        var task = lesson == null ? null : unsolvedTask(lesson);
        boolean hard = hardModeActive(u, lang);
        if (task == null || "HARD".equals(task.get("mode")) == hard || redo(u, task.get("id")) || retakes.outsideIterations(((Number) lesson.get("id")).longValue(), ((Number) task.get("id")).longValue()))
            return false;
        if (db.update("update lesson_tasks set replaced_at=? where lesson_id=? and task_id=? and replaced_at is null", Instant.now().toString(), lesson.get("id"), task.get("id")) == 0)
            return false;
        log.info("Task {} of lesson {} replaced: student {} switched to {} tasks", task.get("id"), lesson.get("id"), u, hard ? "hard" : "regular");
        return true;
    }

    @PatchMapping("/admin/students/{id}/llm")
    public Map<String, Object> studentLlm(@PathVariable long id, @RequestBody Map<String, Boolean> b, HttpServletRequest r) {
        admin(r);
        db.update("update users set llm_enabled=? where id=? and role='STUDENT'", Boolean.TRUE.equals(b.get("enabled")) ? 1 : 0, id);
        return Map.of("id", id, "enabled", Boolean.TRUE.equals(b.get("enabled")));
    }

    /**
     * Sets a new password and signs the student out everywhere, so an old password cannot keep a session alive.
     */
    @PatchMapping("/admin/students/{id}/password")
    public Map<String, Object> studentPassword(@PathVariable long id, @RequestBody Map<String, String> b, HttpServletRequest r) {
        admin(r);
        String password = b.get("password");
        validatePassword(password);
        if (db.update("update users set password_hash=? where id=? and role='STUDENT'", passwords.encode(password), id) == 0)
            throw bad("STUDENT_NOT_FOUND", "Студент не найден");
        int sessions = db.update("delete from sessions where user_id=?", id);
        // A new password set by the teacher also lifts a sign-in lock after wrong passwords.
        db.queryForList("select login from users where id=?", String.class, id).forEach(l -> loginFailures.remove(l.toLowerCase(java.util.Locale.ROOT)));
        log.info("Password changed for student {} by admin {}; {} session(s) closed", id, uid(r), sessions);
        return Map.of("id", id, "sessionsClosed", sessions);
    }

    /**
     * Deletes a student and everything that belongs only to them: sessions, diagnostic, lessons with their submissions
     * and chat, progress and credit. Shared content (tasks, explanations) stays. LLM usage rows stay for analytics but
     * lose the link to the person. Irreversible, so the client must send the student's login as confirmation.
     */
    @DeleteMapping("/admin/students/{id}")
    @Transactional
    public Map<String, Object> deleteStudent(@PathVariable long id, @RequestBody(required = false) Map<String, String> b, HttpServletRequest r) {
        admin(r);
        var rows = db.queryForList("select login,display_name from users where id=? and role='STUDENT'", id);
        if (rows.isEmpty()) throw bad("STUDENT_NOT_FOUND", "Студент не найден");
        String login = (String) rows.getFirst().get("login");
        if (b == null || !login.equals(b.get("confirmLogin")))
            throw bad("CONFIRMATION_REQUIRED", "Для удаления введите логин студента");
        String lessons = "(select id from lessons where user_id=?)";
        db.update("delete from skill_iteration_credits where user_id=?", id);
        int submissions = db.update("delete from submissions where lesson_id in " + lessons, id);
        int messages = db.update("delete from chat_messages where lesson_id in " + lessons, id);
        db.update("delete from lesson_tasks where lesson_id in " + lessons, id);
        db.update("delete from topic_retakes where user_id=?", id);
        db.update("delete from topic_reopens where user_id=?", id);
        db.update("delete from skill_iterations where user_id=? or lesson_id in " + lessons, id, id);
        int lessonCount = db.update("delete from lessons where user_id=?", id);
        db.update("update submissions set revoked_by=null where revoked_by=?", id);
        db.update("update submissions set accepted_by=null where accepted_by=?", id);
        db.update("delete from pair_results where user_id=?", id);
        db.update("delete from board_tests where user_id=?", id);
        for (String table : List.of("pending_redos", "successful_task_credit", "student_skills", "diagnostic_answers", "diagnostic_skill_results", "student_languages", "sessions"))
            db.update("delete from " + table + " where user_id=?", id);
        int llmCalls = db.update("update llm_calls set user_id=null where user_id=?", id);
        db.update("delete from users where id=?", id);
        log.info("Student account {} ({}) deleted by admin {}: {} lessons, {} submissions, {} chat messages removed; {} LLM usage rows kept without the user", id, login, uid(r), lessonCount, submissions, messages, llmCalls);
        return obj("id", id, "lessons", lessonCount, "submissions", submissions, "chatMessages", messages);
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 6)
            throw bad("WEAK_PASSWORD", "Пароль должен быть не короче 6 символов");
        if (password.length() > 200) throw bad("WEAK_PASSWORD", "Пароль слишком длинный");
    }

    /**
     * Usage of the LLM over the last N days: totals, per day, per purpose, language and student, task acceptance and recent errors.
     */
    @GetMapping("/admin/llm/usage")
    public Map<String, Object> llmUsage(@RequestParam(name = "days", defaultValue = "30") int days, HttpServletRequest r) {
        admin(r);
        int period = Math.max(1, Math.min(365, days));
        String since = "-" + period + " days";
        String where = " from llm_calls c where c.created_at>=datetime('now',?)";
        var totals = db.queryForMap("select count(*) as calls,coalesce(sum(c.status<>'OK'),0) as errors,coalesce(sum(c.status='TIMEOUT'),0) as timeouts,coalesce(round(avg(case when c.status='OK' then c.duration_ms end)),0) as avgMs,coalesce(sum(c.input_tokens),0) as inputTokens,coalesce(sum(c.cached_input_tokens),0) as cachedTokens,coalesce(sum(c.output_tokens),0) as outputTokens,coalesce(sum(c.reasoning_tokens),0) as reasoningTokens,coalesce(sum(c.total_tokens),0) as totalTokens,coalesce(sum(c.total_tokens is not null),0) as callsWithTokens,count(distinct c.user_id) as students,coalesce(sum(c.outcome='ACCEPTED'),0) as tasksAccepted,coalesce(sum(c.outcome='REJECTED'),0) as tasksRejected" + where, since);
        var durations = db.queryForList("select c.duration_ms" + where + " and c.status='OK' order by c.duration_ms", Long.class, since);
        totals.put("p95Ms", durations.isEmpty() ? 0 : durations.get(Math.min(durations.size() - 1, (int) Math.ceil(durations.size() * 0.95) - 1)));
        var byDay = db.queryForList("select date(c.created_at) as day,count(*) as calls,coalesce(sum(c.status<>'OK'),0) as errors,coalesce(sum(c.total_tokens),0) as tokens" + where + " group by date(c.created_at) order by day", since);
        var byPurpose = db.queryForList("select c.purpose,max(c.reasoning_effort) as effort,(select x.model from llm_calls x where x.purpose=c.purpose and x.created_at>=datetime('now',?) order by x.id desc limit 1) as model,count(*) as calls,coalesce(sum(c.status<>'OK'),0) as errors,coalesce(round(avg(case when c.status='OK' then c.duration_ms end)),0) as avgMs,coalesce(sum(c.total_tokens),0) as tokens" + where + " group by c.purpose order by calls desc", since, since);
        var byLanguage = db.queryForList("select c.language,count(*) as calls,coalesce(sum(c.total_tokens),0) as tokens" + where + " and c.purpose<>'TRANSLATION' group by c.language order by calls desc", since);
        var byStudent = db.queryForList("select c.user_id as userId,coalesce(u.display_name,'—') as displayName,u.login,u.group_name as groupName,count(*) as calls,coalesce(sum(c.purpose='CHAT'),0) as chatTurns,coalesce(sum(c.status<>'OK'),0) as errors,coalesce(sum(c.total_tokens),0) as tokens,max(c.created_at) as lastAt from llm_calls c left join users u on u.id=c.user_id where c.created_at>=datetime('now',?) and c.purpose<>'TRANSLATION' group by c.user_id order by calls desc limit 100", since);
        var errors = db.queryForList("select c.created_at as createdAt,c.purpose,case when c.purpose='TRANSLATION' then null else c.language end as language,c.status,c.error,c.duration_ms as durationMs,u.display_name as displayName from llm_calls c left join users u on u.id=c.user_id where c.created_at>=datetime('now',?) and c.status<>'OK' order by c.created_at desc,c.id desc limit 20", since);
        return obj("days", period, "totals", totals, "byDay", byDay, "byPurpose", byPurpose, "byLanguage", byLanguage, "byStudent", byStudent, "recentErrors", errors, "llm", llm(uid(r)));
    }

    @GetMapping("/admin/students/{id}")
    public Map<String, Object> student(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var s = participantFlag(db.queryForMap("select id,login,display_name as displayName,llm_enabled as llmEnabled,hard_mode_allowed as hardModeAllowed,hard_mode_on as hardModeOn,group_name as \"group\",session_participant as sessionParticipant from users where id=? and role='STUDENT'", id));
        s.put("hardModeCourses", hardModeCourses(id));
        var byLanguage = new LinkedHashMap<String, Object>();
        var retakesByLanguage = new LinkedHashMap<String, Object>();
        var practiceByLanguage = new LinkedHashMap<String, Object>();
        for (Language lang : Language.values()) {
            byLanguage.put(lang.name(), progress(id, lang));
            retakesByLanguage.put(lang.name(), retakes.times(id, lang));
            practiceByLanguage.put(lang.name(), practices.history(id, lang));
        }
        return Map.of("student", s, "progress", progress(id, Language.JAVA), "progressByLanguage", byLanguage, "retakesByLanguage", retakesByLanguage, "practiceByLanguage", practiceByLanguage, "llm", llm(id));
    }

    @GetMapping("/admin/students/{id}/lessons")
    public Map<String, Object> lessons(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        return Map.of("lessons", db.queryForList("select id,coalesce(language_lesson_number,lesson_number) as number,language,started_at as startedAt,finished_at as finishedAt,finish_reason as finishReason from lessons where user_id=? order by lesson_number", id));
    }

    /**
     * Rebuilds one skill's practice progress from the credited solutions that remain, lesson by lesson, with the same
     * credit() rules that produced it, without solutions from before the topic was reopened (TopicReopens). Diagnostic
     * confirmation is separate and untouched.
     */

    /**
     * The same as the student's own «Завершить урок», for any student's open lesson.
     */
    @PostMapping("/admin/students/{id}/lessons/{lessonId}/finish")
    public Map<String, Object> finishStudentLesson(@PathVariable long id, @PathVariable long lessonId, HttpServletRequest r) {
        admin(r);
        if (!finishLesson(id, lessonId, "TEACHER")) throw bad("LESSON_NOT_ACTIVE", "Активный урок не найден");
        log.info("Lesson {} of student {} finished by admin {}", lessonId, id, uid(r));
        return Map.of("lesson", lesson(lessonId));
    }

    /**
     * Cancels an accepted solution: the student has to solve the task again. Accepted submissions in this lesson are
     * kept in history but marked revoked and stop counting as passed; the task credit is removed and the progress of
     * its skills is recomputed by replaying the normal crediting rules over the remaining credited lessons. The task
     * comes back first: it is unsolved again in an open lesson, otherwise it is assigned at the start of the next one.
     */
    @PostMapping("/admin/students/{id}/lessons/{lessonId}/tasks/{taskId}/revoke")
    @Transactional
    public Map<String, Object> revokeTask(@PathVariable long id, @PathVariable long lessonId, @PathVariable long taskId, HttpServletRequest r) {
        admin(r);
        var lessonRows = db.queryForList("select finished_at,language from lessons where id=? and user_id=?", lessonId, id);
        if (lessonRows.isEmpty()) throw bad("LESSON_NOT_FOUND", "Урок не найден");
        int revoked = db.update("update submissions set passed=0,revoked_at=?,revoked_by=? where lesson_id=? and task_id=? and passed=1", Instant.now().toString(), uid(r), lessonId, taskId);
        if (revoked == 0) throw bad("NOTHING_TO_REVOKE", "У этой задачи нет принятого решения в уроке");
        db.update("delete from successful_task_credit where user_id=? and task_id=?", id, taskId);
        var creditedSkills = new HashSet<>(db.queryForList("select skill_code from skill_iteration_credits where user_id=? and task_id=?", String.class, id, taskId));
        db.update("delete from skill_iteration_credits where user_id=? and task_id=?", id, taskId);
        var skills = db.queryForList("select skill_code from task_target_skills where task_id=?", String.class, taskId);
        for (String skill : skills) if (!accelerated.initialized(id, skill) || creditedSkills.contains(skill)) replayProgress(id, skill);
        boolean openLesson = lessonRows.getFirst().get("finished_at") == null;
        // A re-take's or a practice's task is not an obligation: it is not queued for the next lesson.
        if (!openLesson && !retakes.outsideIterations(lessonId, taskId))
            db.update("insert or ignore into pending_redos(user_id,task_id) values(?,?)", id, taskId);
        log.info("Admin {} revoked accepted task {} of student {} in lesson {} ({} submission(s)); skills {} recalculated", uid(r), taskId, id, lessonId, revoked, skills);
        return obj("revokedSubmissions", revoked, "skills", skills, "redoInOpenLesson", openLesson);
    }

    /**
     * «Засчитать»: the teacher accepts an attempt the checks rejected. The attempt becomes passed (accepted_at/by), the task is
     * credited and the progress of its skills is replayed, so the attempt counts at its own time, as if the checks had passed
     * it; a redo of the task leaves the queue. Undone by the ordinary revoke.
     */
    @PostMapping("/admin/students/{id}/lessons/{lessonId}/submissions/{submissionId}/accept")
    @Transactional
    public Map<String, Object> acceptSubmission(@PathVariable long id, @PathVariable long lessonId, @PathVariable long submissionId, HttpServletRequest r) {
        admin(r);
        var rows = db.queryForList("select s.task_id,s.passed,s.revoked_at from submissions s join lessons l on l.id=s.lesson_id where s.id=? and s.lesson_id=? and l.user_id=?", submissionId, lessonId, id);
        if (rows.isEmpty()) throw bad("SUBMISSION_NOT_FOUND", "Попытка не найдена");
        var row = rows.getFirst();
        long taskId = ((Number) row.get("task_id")).longValue();
        if (((Number) row.get("passed")).intValue() == 1 || row.get("revoked_at") != null) throw bad("NOT_REJECTED", "Эту попытку проверка не отклоняла или её зачёт уже отменён");
        if (count("select count(*) from submissions where lesson_id=? and task_id=? and passed=1", lessonId, taskId) > 0) throw bad("ALREADY_ACCEPTED", "Задача в этом уроке уже засчитана");
        db.update("update submissions set passed=1,accepted_at=?,accepted_by=? where id=?", Instant.now().toString(), uid(r), submissionId);
        db.update("insert or ignore into successful_task_credit(user_id,task_id) values(?,?)", id, taskId);
        db.update("delete from pending_redos where user_id=? and task_id=?", id, taskId);
        var skills = db.queryForList("select skill_code from task_target_skills where task_id=?", String.class, taskId);
        // An accelerated topic keeps its credits per submission (AcceleratedProgress), an ordinary one is replayed in order.
        int number = db.queryForObject("select coalesce(language_lesson_number,lesson_number) from lessons where id=?", Integer.class, lessonId);
        if (!retakes.outsideIterations(lessonId, taskId))
            for (String skill : skills) if (accelerated.initialized(id, skill)) credit(id, skill, lessonId, number, taskId, submissionId); else replayProgress(id, skill);
        practices.solved(lessonId, taskId);
        log.info("Admin {} accepted rejected submission {} (task {}) of student {} in lesson {}; skills {} recalculated", uid(r), submissionId, taskId, id, lessonId, skills);
        return obj("acceptedSubmission", submissionId, "skills", skills);
    }

    /**
     * A task sent back during a lesson and not solved before the lesson ended must not get lost: it moves to the redo queue.
     */
    private void queueUnsolvedRedos(long user, long lessonId) {
        db.update("insert or ignore into pending_redos(user_id,task_id) select ?,lt.task_id from lesson_tasks lt where lt.lesson_id=? "
                          + "and lt.retake_id is null and exists(select 1 from submissions s where s.lesson_id=lt.lesson_id and s.task_id=lt.task_id and s.revoked_at is not null) "
                          + "and not exists(select 1 from submissions s where s.lesson_id=lt.lesson_id and s.task_id=lt.task_id and s.passed=1)", user, lessonId);
    }

    private void replayProgress(long user, String skill) {
        if (accelerated.initialized(user, skill)) { accelerated.project(user, skill, false); return; }
        db.update("delete from skill_iterations where user_id=? and skill_code=?", user, skill);
        db.update("update student_skills set completed_iterations=0,iteration_successes=0,first_iteration_lesson_number=null,mastered=0 where user_id=? and skill_code=?", user, skill);
        var events = db.queryForList("select l.id,coalesce(l.language_lesson_number,l.lesson_number) as number,s.task_id from lessons l join submissions s on s.lesson_id=l.id and s.passed=1 and s.revoked_at is null join successful_task_credit c on c.task_id=s.task_id and c.user_id=l.user_id join task_target_skills ts on ts.task_id=s.task_id and ts.skill_code=? where l.user_id=? and not exists(select 1 from lesson_tasks lt where lt.lesson_id=l.id and lt.task_id=s.task_id and lt.retake_id is not null) and s.id>coalesce((select max(o.last_submission_id) from topic_reopens o where o.user_id=l.user_id and o.skill_code=ts.skill_code),0) group by l.id,s.task_id order by number,l.id,min(s.id)", skill, user);
        var seen = new HashSet<Long>();
        for (var e : events)
            if (seen.add(((Number) e.get("task_id")).longValue()))
                credit(user, skill, ((Number) e.get("id")).longValue(), ((Number) e.get("number")).intValue(), ((Number) e.get("task_id")).longValue(), 0);
    }

    @GetMapping("/admin/students/{id}/lessons/{lessonId}")
    public Map<String, Object> lessonDetail(@PathVariable long id, @PathVariable long lessonId, HttpServletRequest r) {
        admin(r);
        var l = db.queryForMap("select id,coalesce(language_lesson_number,lesson_number) as number,language,started_at as startedAt,finished_at as finishedAt,finish_reason as finishReason from lessons where id=? and user_id=?", lessonId, id);
        var tasks = db.queryForList("select t.id,t.title,t.statement,t.mode='HARD' as hard,t.mode=? as integrative,x.replaced_at is not null as replaced,x.replaced_at as replacedAt,(select k.title from skills k join task_target_skills ts on ts.skill_code=k.code where ts.task_id=t.id limit 1) as skillTitle,(select k.title from topic_retakes rt join skills k on k.code=rt.skill_code where rt.id=x.retake_id and rt.kind=?) as retakeSkill,exists(select 1 from topic_retakes rt where rt.id=x.retake_id and rt.kind=?) as practice from tasks t join lesson_tasks x on x.task_id=t.id where x.lesson_id=? order by x.rowid", AttestationBank.INTEGRATIVE.mode(), TopicRetakes.TOPIC, AttestationPractice.KIND, lessonId);
        for (var t : tasks) {
            t.put("integrative", ((Number) t.get("integrative")).intValue() == 1);
            t.put("practice", ((Number) t.get("practice")).intValue() == 1);
            var submissions = db.queryForList("select id,source_code as sourceCode,passed,runner_output as output,console_json,grader,review_json,created_at as createdAt,revoked_at as revokedAt,accepted_at as acceptedAt from submissions where lesson_id=? and task_id=? order by id", lessonId, t.get("id"));
            for (var x : submissions) {
                x.put("console", consoleView(x.remove("console_json")));
                Object reviewJson = x.remove("review_json");
                x.put("review", reviewJson == null ? null : jsonValue((String) reviewJson));
            }
            t.put("submissions", submissions);
            if (t.get("skillTitle") instanceof String title) t.put("skillTitle", translations.text(title, "skill-title", List.of()));
        }
        var chat = db.queryForList("select id,role,content,created_at as createdAt,task_id as taskId from chat_messages where lesson_id=? order by id", lessonId);
        LessonChatPlacement.place(tasks, chat);
        return Map.of("lesson", l, "chat", chat, "tasks", tasks);
    }

    /**
     * The task of the lesson solved last, while no newer task waits: the one still on the student's screen before «Следующая задача».
     */
    private Long lastSolvedTask(Map<String, Object> lesson) {
        var rows = db.queryForList("select lt.task_id from lesson_tasks lt join tasks t on t.id=lt.task_id where lt.lesson_id=? and lt.replaced_at is null and t.active=1 order by lt.rowid desc limit 1", Long.class, lesson.get("id"));
        if (rows.isEmpty()) return null;
        return count("select count(*) from submissions where lesson_id=? and task_id=? and passed=1", lesson.get("id"), rows.getFirst()) > 0 ? rows.getFirst() : null;
    }

    /**
     * solvedTaskId: the student asks about a task already solved (see lastSolvedTask); otherwise the current unsolved task.
     */
    private TutorContext tutorContext(Language lang, Map<String, Object> lesson, Long solvedTaskId, String currentEditorSource, String consoleOutput) {
        long lessonId = ((Number) lesson.get("id")).longValue();
        var taskRows = solvedTaskId != null
                ? db.queryForList("select t.id,t.title,t.statement,ts.skill_code from tasks t join task_target_skills ts on ts.task_id=t.id where t.id=? limit 1", solvedTaskId)
                : db.queryForList("select t.id,t.title,t.statement,ts.skill_code from lesson_tasks lt join tasks t on t.id=lt.task_id join task_target_skills ts on ts.task_id=t.id where lt.lesson_id=? and lt.replaced_at is null and t.active=1 and not exists(select 1 from submissions x where x.lesson_id=lt.lesson_id and x.task_id=lt.task_id and x.passed=1) order by lt.rowid desc limit 1", lessonId);
        String skillCode = null, skillTitle = null;
        Long taskId = null;
        String taskTitle = null, taskStatement = null, source = null, output = null, submissionConsole = null;
        Boolean passed = null;
        if (!taskRows.isEmpty()) {
            var task = taskRows.getFirst();
            taskId = ((Number) task.get("id")).longValue();
            taskTitle = (String) task.get("title");
            taskStatement = (String) task.get("statement");
            skillCode = (String) task.get("skill_code");
            var titleRows = db.queryForList("select title from skills where code=?", skillCode);
            skillTitle = titleRows.isEmpty() ? skillCode : (String) titleRows.getFirst().get("title");
            var submission = db.queryForList("select source_code,passed,runner_output,console_json from submissions where lesson_id=? and task_id=? order by id desc limit 1", lessonId, taskId);
            if (!submission.isEmpty()) {
                var last = submission.getFirst();
                source = (String) last.get("source_code");
                passed = ((Number) last.get("passed")).intValue() == 1;
                output = (String) last.get("runner_output");
                submissionConsole = consoleText(last.get("console_json"));
            }
        }
        return new TutorContext(lang, lessonId, ((Number) lesson.get("number")).intValue(), skillCode, skillTitle, taskId, taskTitle, taskStatement, currentEditorSource, source, passed, output, submissionConsole, consoleOutput, taskId != null && retakes.retakeOf(lessonId, taskId) != null);
    }

    private String consoleText(Object stored) {
        if (!(consoleView(stored) instanceof Map<?, ?> c)) return null;
        return "статус=" + c.get("status") + "\nвывод:\n" + (c.get("stdout") instanceof String out && !out.isEmpty() ? out : "(пусто)") + (c.get("error") instanceof String e && !e.isBlank() ? "\nошибка:\n" + e : "");
    }

    private Map<String, Object> status(Map<String, Object> u) {
        var status = new LinkedHashMap<String, Object>(Map.of("user", viewUser(u), "llm", llm(((Number) u.get("id")).longValue()), "runner", runner(Language.JAVA)));
        Long counter = metrikaCounter();
        if (counter != null && "STUDENT".equals(u.get("role"))) status.put("metrikaCounter", counter);
        return status;
    }

    private Map<String, Object> viewUser(Map<String, Object> u) {
        boolean allowed = u.get("hard_mode_allowed") instanceof Number a && a.intValue() == 1;
        var view = new LinkedHashMap<String, Object>(Map.of("id", u.get("id"), "login", u.get("login"), "role", u.get("role"), "displayName", u.get("display_name"), "llmEnabled", u.get("llm_enabled"), "hardModeAllowed", allowed, "hardModeOn", allowed && u.get("hard_mode_on") instanceof Number on && on.intValue() == 1));
        view.put("uiLocale", u.get("ui_locale"));
        if ("STUDENT".equals(u.get("role"))) {
            view.put("hardModeCourses", hardModeCourses(((Number) u.get("id")).longValue()));
            view.put("acceleratedModeCourses", acceleratedCourses(((Number) u.get("id")).longValue()));
        }
        return view;
    }

    private Map<String, Object> llm(long id) {
        return chatStatus(id).asMap();
    }

    /**
     * The assistant's status for a student: in hard mode it can be switched off separately. Task generation uses tutor.status and is not affected.
     */
    private Map<String, Object> llm(long id, Language lang) {
        return chatStatus(id, lang).asMap();
    }

    private LlmStatus chatStatus(long id) {
        return chatStatus(id, null);
    }

    /**
     * lang: the course of the chat; hard mode counts only where it is active. Without a course, a switched-on hard mode counts.
     */
    private LlmStatus chatStatus(long id, Language lang) {
        var s = tutor.status(id);
        boolean hard = lang == null ? hardModeOn(id) : hardModeActive(id, lang);
        return s.available() && !llmSettings.hardModeChat() && hard ? new LlmStatus(s.globallyEnabled(), s.studentEnabled(), false, "DISABLED_IN_HARD_MODE", s.model()) : s;
    }

    private Map<String, Object> runner(Language lang) {
        var state = codeRunner.status(lang);
        return obj("available", state.available(), "reason", state.reason(), "language", lang.name(), "version", state.version());
    }

    /**
     * Practice progress and, separately, the diagnostic result per topic. A confirmed topic is not shown as practiced.
     */
    private List<Map<String, Object>> progress(long u, Language lang) {
        var rows = db.queryForList("select s.code as skillCode,s.title,s.block_no as blockNo,coalesce(x.completed_iterations,0) as completedIterations,coalesce(x.iteration_successes,0) as iterationSuccesses,coalesce(x.mastered,0) as mastered,x.first_iteration_lesson_number as firstLesson,d.correct as diagnosticCorrect,d.total as diagnosticTotal,coalesce(d.confirmed,0) as confirmedByDiagnostic from skills s left join student_skills x on x.skill_code=s.code and x.user_id=? left join diagnostic_skill_results d on d.skill_code=s.code and d.user_id=? where s.language=? order by s.sort_order", u, u, lang.name());
        var titles = translations.cachedTexts(rows.stream().map(row -> (String) row.get("title")).toList(), "skill-title");
        var lesson = active(u, lang);
        int current = lesson != null ? ((Number) lesson.get("number")).intValue()
                : count("select coalesce(max(language_lesson_number),0) from lessons where user_id=? and language=?", u, lang.name()) + 1;
        for (int i = 0; i < rows.size(); i++) {
            var row = rows.get(i);
            row.put("title", titles.get(i));
            row.put("dueIn", dueIn(row, u, current));
            row.remove("firstLesson");
        }
        return rows;
    }

    /**
     * Lessons until a started topic's next repetition, counted from the open lesson (or the next one to start); null — not started, closed or accelerated.
     */
    private Integer dueIn(Map<String, Object> row, long u, int current) {
        int completed = ((Number) row.get("completedIterations")).intValue(), successes = ((Number) row.get("iterationSuccesses")).intValue();
        if (completed + successes == 0 || ((Number) row.get("mastered")).intValue() == 1 || ((Number) row.get("confirmedByDiagnostic")).intValue() == 1
            || accelerated.initialized(u, (String) row.get("skillCode"))) return null;
        var topic = new IterationRule.Topic(completed, successes, row.get("firstLesson") instanceof Number n ? n.intValue() : null);
        for (int ahead = 0; ahead <= 3; ahead++) if (IterationRule.due(topic, current + ahead)) return ahead;
        return null;
    }

    /**
     * Applies IterationRule to a newly credited task's topic; the progress analytics replays history with the same rule.
     */
    private void credit(long user, String skill, long lessonId, int lessonNumber, long task, long submission) {
        db.update("insert or ignore into student_skills(user_id,skill_code) values(?,?)", user, skill);
        if (accelerated.initialized(user, skill)) {
            accelerated.credit(user, skill, lessonId, lessonNumber, task, submission);
            return;
        }
        var x = db.queryForMap("select completed_iterations,iteration_successes,first_iteration_lesson_number from student_skills where user_id=? and skill_code=?", user, skill);
        var before = new IterationRule.Topic(((Number) x.get("completed_iterations")).intValue(), ((Number) x.get("iteration_successes")).intValue(), x.get("first_iteration_lesson_number") == null ? null : ((Number) x.get("first_iteration_lesson_number")).intValue());
        boolean iterationInLesson = count("select count(*) from skill_iterations where user_id=? and skill_code=? and lesson_id=?", user, skill, lessonId) > 0;
        var after = IterationRule.credit(before, lessonNumber, iterationInLesson);
        if (after.completed() == before.completed()) {
            if (after.successes() != before.successes())
                db.update("update student_skills set iteration_successes=? where user_id=? and skill_code=?", after.successes(), user, skill);
            return;
        }
        db.update("insert into skill_iterations(user_id,skill_code,iteration_number,lesson_id) values(?,?,?,?)", user, skill, after.completed(), lessonId);
        db.update("update student_skills set completed_iterations=?,iteration_successes=0,first_iteration_lesson_number=?,mastered=? where user_id=? and skill_code=?", after.completed(), after.firstLesson(), after.mastered() ? 1 : 0, user, skill);
    }

    private int remainingTopics(long userId, Language lang) {
        return count("select count(*) from skills s cross join (select ? as uid) x2 left join student_skills x on x.skill_code=s.code and x.user_id=x2.uid where s.language=? and " + NEEDS_PRACTICE, userId, lang.name());
    }
    /**
     * Picks one skill and keeps the student on it: an iteration already started in this lesson is finished first,
     * then scheduled repetitions (iterations 2 and 3 are only valid on their lesson), then new topics in course order.
     */

    private Map<String, Object> nextSkill(long userId, Language lang, int lessonNumber, long lessonId) {
        var rows = db.queryForList("select s.code,s.title,s.block_no,coalesce(x.completed_iterations,0) completed,coalesce(x.iteration_successes,0) successes,coalesce(x.first_iteration_lesson_number,0) first from skills s cross join (select ? as uid) x2 left join student_skills x on x.skill_code=s.code and x.user_id=x2.uid where s.language=? and " + NEEDS_PRACTICE + " and (s.prerequisite_code is null or exists(select 1 from student_skills p where p.user_id=x2.uid and p.skill_code=s.prerequisite_code and p.mastered=1)) "
                                           // A lesson completes at most one iteration of a topic (IterationRule.credit): after an overdue repetition the next one is due by the schedule, but waits for the next lesson.
                                           + "and not exists(select 1 from skill_iterations i where i.user_id=x2.uid and i.skill_code=s.code and i.lesson_id=?) order by s.block_no,s.sort_order", userId, lang.name(), lessonId);
        var due = new ArrayList<Map<String, Object>>();
        for (var row : rows) {
            int completed = ((Number) row.get("completed")).intValue(), first = ((Number) row.get("first")).intValue();
            if (IterationRule.due(new IterationRule.Topic(completed, 0, completed == 0 ? null : first), lessonNumber))
                due.add(row);
        }
        if (due.isEmpty()) return null;
        for (var row : due) if (solvedInLesson(userId, lessonId, (String) row.get("code")) > 0) return skillView(row);
        for (var row : due) if (((Number) row.get("completed")).intValue() > 0) return skillView(row);
        for (var row : due) if (((Number) row.get("successes")).intValue() > 0) return skillView(row);
        // Without generation a topic with an empty bank would block the lesson, so take the first topic that still has tasks.
        if (!tutor.status(userId).available() || !codeRunner.status(lang).available())
            for (var row : due)
                if (count("select count(*) from tasks t join task_target_skills ts on ts.task_id=t.id where t.active=1 and t.mode='NORMAL' and ts.skill_code=? and not exists(select 1 from successful_task_credit c where c.user_id=? and c.task_id=t.id) and not exists(select 1 from lesson_tasks x where x.lesson_id=? and x.task_id=t.id)", row.get("code"), userId, lessonId) > 0)
                    return skillView(row);
        return skillView(due.getFirst());
    }

    /**
     * The open lesson of this language; "number" is the per-language lesson number that drives the iteration schedule.
     */
    private Map<String, Object> active(long u, Language lang) {
        var x = db.queryForList("select id,language_lesson_number as number,language,started_at as startedAt,last_activity_at as lastActivityAt,finish_reason as finishReason from lessons where user_id=? and language=? and finished_at is null order by id desc", u, lang.name());
        if (x.isEmpty()) return null;
        x.getFirst().put("idleMinutes", idleMinutes);
        return x.getFirst();
    }

    private Map<String, Object> lesson(long id) {
        var l = db.queryForMap("select id,language_lesson_number as number,language,started_at as startedAt,finished_at as finishedAt,last_activity_at as lastActivityAt,finish_reason as finishReason from lessons where id=?", id);
        l.put("idleMinutes", idleMinutes);
        return l;
    }

    private boolean diagnosticDone(long u, Language lang) {
        return count("select count(*) from student_languages where user_id=? and language=? and diagnostic_completed_at is not null", u, lang.name()) > 0;
    }

    private void requireDiagnostic(long u, Language lang) {
        if (!diagnosticDone(u, lang)) throw bad("DIAGNOSTIC_REQUIRED", "Сначала пройди диагностику");
    }

    private int count(String q, Object... p) {
        return db.queryForObject(q, Integer.class, p);
    }

    private long uid(HttpServletRequest r) {
        return ((Number) user(r).get("id")).longValue();
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> user(HttpServletRequest r) {
        return (Map<String, Object>) r.getAttribute("user");
    }

    private long student(HttpServletRequest r) {
        if (!"STUDENT".equals(user(r).get("role"))) throw bad("FORBIDDEN", "Нужна роль STUDENT");
        return uid(r);
    }

    /**
     * A student in a lesson (lesson, attempts, console, assistant): refused while his attestation at the board runs.
     */
    private long learner(HttpServletRequest r) {
        long u = student(r);
        boardTests.requireNoAttestation(u);
        return u;
    }

    private void admin(HttpServletRequest r) {
        if (!"ADMIN".equals(user(r).get("role"))) throw bad("FORBIDDEN", "Нужна роль ADMIN");
    }

    private Optional<String> cookie(HttpServletRequest r) {
        return r.getCookies() == null ? Optional.empty() : Arrays.stream(r.getCookies()).filter(c -> c.getName().equals("adaptive_session")).map(Cookie::getValue).findFirst();
    }

    private String randomToken() {
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    private Object json(Object value) {
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().readValue((String) value, List.class);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private Map<String, Object> obj(Object... entries) {
        var m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < entries.length; i += 2) m.put((String) entries[i], entries[i + 1]);
        return m;
    }

    private ApiError bad(String c, String m) {
        return new ApiError(c, m);
    }

    /**
     * A generated task (null when none) and why not: the LLM, its limits, the runner or a failed validation; attempted — the generator was asked.
     */
    private record Generated(Long taskId, String reason, boolean attempted) {
    }

    /**
     * The console run with its timing: queueNs — scheduled to started; pistonNs — the Piston request itself.
     */
    record TimedConsole(PistonCodeRunner.Console console, long queueNs, long pistonNs) {
    }

    /**
     * Sliding window per student, in memory: runs are free practice, a restart simply resets the window.
     */
    static final class RunLimiter {
        private final int limit;
        private final long windowMs;
        private final ConcurrentHashMap<Long, ArrayDeque<Long>> runs = new ConcurrentHashMap<>();

        RunLimiter(int limit, long windowMs) {
            this.limit = limit;
            this.windowMs = windowMs;
        }

        /**
         * 0 and counts the run when allowed; otherwise seconds until the oldest run leaves the window.
         */
        long retryAfterSeconds(long user) {
            var times = runs.computeIfAbsent(user, k -> new ArrayDeque<>());
            long now = System.currentTimeMillis();
            synchronized (times) {
                while (!times.isEmpty() && now - times.peekFirst() >= windowMs) times.pollFirst();
                if (times.size() >= limit) return Math.max(1, (times.peekFirst() + windowMs - now + 999) / 1000);
                times.addLast(now);
                return 0;
            }
        }
    }
}

@ResponseStatus(HttpStatus.BAD_REQUEST)
class ApiError extends RuntimeException {
    final String code;

    ApiError(String c, String m) {
        super(m);
        code = c;
    }
}

/**
 * An ApiError answered with 404: an unknown group or pair.
 */
class NotFoundError extends ApiError {
    NotFoundError(String c, String m) {
        super(c, m);
    }
}

class InvalidGeneratedContentException extends RuntimeException {
    InvalidGeneratedContentException(String reason) {
        super(reason);
    }
}

@RestControllerAdvice
class Errors {
    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(Errors.class);
    private final ContentTranslations translations;
    private final Set<String> fixedMessages;

    Errors(JdbcTemplate db, LlmTutor tutor, com.fasterxml.jackson.databind.ObjectMapper json) throws java.io.IOException {
        translations = new ContentTranslations(db, tutor);
        try (var in = new org.springframework.core.io.ClassPathResource("server-error-messages.json").getInputStream()) {
            fixedMessages = Set.copyOf(json.readValue(in, new com.fasterxml.jackson.core.type.TypeReference<List<String>>() {}));
        }
    }

    /** A row asked by id that isn't there (e.g. another student's lesson id): 404, not 500. */
    @ExceptionHandler(org.springframework.dao.EmptyResultDataAccessException.class)
    ResponseEntity<?> missing(org.springframework.dao.EmptyResultDataAccessException e) {
        log.info("Rejected request: NOT_FOUND ({})", e.getMessage());
        return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("error", "NOT_FOUND", "message", translations.text("Не найдено", "system-error", List.of())));
    }

    /** A body field of the wrong type ({"answers":"x"}, a taskId that isn't a number): 400, not 500. */
    @ExceptionHandler({ClassCastException.class, NumberFormatException.class})
    ResponseEntity<?> malformed(RuntimeException e) {
        log.warn("Rejected malformed request: {}", e.toString());
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", "INVALID_REQUEST", "message", translations.text("Неверный формат запроса", "system-error", List.of())));
    }

    @ExceptionHandler(ApiError.class)
    ResponseEntity<?> api(ApiError e) {
        log.info("Rejected request: {} ({})", e.code, e.getMessage());
        String message = fixedMessages.contains(e.getMessage()) ? translations.text(e.getMessage(), "system-error", List.of()) : e.getMessage();
        return ResponseEntity.status(e instanceof NotFoundError ? HttpStatus.NOT_FOUND : HttpStatus.BAD_REQUEST).body(Map.of("error", e.code, "message", message));
    }
}
