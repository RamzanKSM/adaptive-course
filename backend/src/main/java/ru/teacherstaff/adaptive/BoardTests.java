package ru.teacherstaff.adaptive;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.text.Collator;
import java.time.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * «К доске»: the teacher calls a student from his laptop with the kinds of items he chose (BoardItems: parsons «Собери
 * программу», fix «Исправь ошибку», code «Напиши код»); the student starts the test within CALL at the board station
 * (BoardStations, no sign-in) or, when the teacher allows it, from his own account; one
 * timer — the sum of the kinds' minutes. The answers are autosaved; the client submits at 0, and the server finishes a
 * test whose time is over (after GRACE) with the last autosaved answers — lazily on every board request and every 15 s
 * (BoardTestFinisher).
 * <p>After the finish every item's program is checked like a lesson attempt; nothing is credited. The weighted grade by
 * the checks, the LLM's verdicts (asynchronous, a platform thread: «частично верно» gives half of a failed item's weight)
 * and the floor of a student ahead of the minimum (floor) give a suggested grade; the teacher sets the final one. The student sees only the test itself and,
 * later, the date, the final grade and the comment. Rules: backend/README.md, «К доске».
 */
@Component
class BoardTests implements DisposableBean {
    static final Duration CALL = Duration.ofMinutes(5), GRACE = Duration.ofSeconds(15);
    /**
     * A student at or below the minimum: the last topics of the minimum that «Собери программу» avoids (code and fix take them).
     */
    static final int PACE_RECENT = 3;
    /**
     * A student ahead of the minimum: «Собери программу» comes from the last topics of the minimum first.
     */
    static final int PARSONS_LAST = 5;
    /**
     * board_tests.source: RANGE — the one rule since 2026-10-22; LEVEL and PACE — older calls (the student's level / the minimum).
     */
    static final String SOURCE_RANGE = "RANGE", SOURCE_LEVEL = "LEVEL", SOURCE_PACE = "PACE";
    /**
     * A member is present with activity in the course within this many minutes or an open lesson.
     */
    static final int PRESENT_MINUTES = 60;
    /**
     * Runs the LLM sees; the oldest of a longer history are left out.
     */
    static final int LLM_RUNS = 10;
    static final int COMMENT_MAX = 1000, EXTEND_MAX_SECONDS = 1800;
    /**
     * Recent finished, cancelled and expired tests stay in the teacher's «active» panel this long.
     */
    static final Duration ACTIVE_RECENT = Duration.ofHours(2);
    static final List<String> GRADES = List.of("2", "3", "4", "5");
    /**
     * app_settings: "true" — a student may start his test from his own account; else only at a board station (BoardStations).
     */
    static final String STUDENT_START_KEY = "board_student_start";
    /**
     * app_settings: the day whose plan line an attestation covers (owner, 2026-10-27: «темп на пн 26.10» for every group); absent — the day of the attestation.
     */
    /** The attestation the teacher holds (AttestationVariants id); the earlier setting of a plan date counts when it names a variant. */
    static final String ATTESTATION_VARIANT_KEY = "attestation_variant", ATTESTATION_PLAN_KEY = "attestation_plan_date";
    /**
     * board_tests.format: TEST — the items the teacher chose; ATTESTATION (owner, 2026-10-27) — one integrative «Напиши код»
     * task of the attestation pool over the group's plan, usually several students at once at their own computers, with
     * lessons and the assistant closed meanwhile (requireNoAttestation). Its time: ATTESTATION_MINUTES unless the teacher says.
     */
    static final String FORMAT_TEST = "TEST", FORMAT_ATTESTATION = "ATTESTATION";
    static final int ATTESTATION_MINUTES = 15;
    /**
     * The lowest grade of a student ahead of the minimum whose items from the minimum all count fully (see floor).
     */
    static final int FLOOR = 4;
    /**
     * Zones of a topic of an item (items_json «zone»): within the minimum for today, or above it (the student is ahead).
     */
    static final String ZONE_MINIMUM = "minimum", ZONE_ABOVE = "above";
    private static final Logger log = LoggerFactory.getLogger(BoardTests.class);
    private final JdbcTemplate db;
    private final Clock clock;
    private final ObjectMapper json;
    private final PistonCodeRunner runner;
    private final TaskVerifier verifier;
    private final LearningContentGenerator generator;
    private final ContentTranslations translations;
    private final ProgressAnalytics analytics;
    private final PairWork pairs;
    /**
     * Checks after a timed-out finish and the LLM assessments: platform threads (see BackgroundThreads).
     */
    private final ExecutorService background = Executors.newCachedThreadPool(BackgroundThreads.named("board-", 0));
    /**
     * «check:<id>» / «assess:<id>» being processed in this process, so that a test is never checked or assessed twice at once.
     */
    private final Set<String> processing = ConcurrentHashMap.newKeySet();
    private final Random random = new SecureRandom();
    private volatile java.util.concurrent.Executor executor = background;
    private final AttestationCheckpoint checkpoint;

    BoardTests(JdbcTemplate db, Clock clock, ObjectMapper json, PistonCodeRunner runner, TaskVerifier verifier, LearningContentGenerator generator,
               ProgressAnalytics analytics, PairWork pairs) {
        this.db = db;
        this.clock = clock;
        this.json = json;
        this.runner = runner;
        this.verifier = verifier;
        this.generator = generator;
        this.translations = new ContentTranslations(db, generator instanceof LlmTutor tutor ? tutor : null);
        this.analytics = analytics;
        this.pairs = pairs;
        this.checkpoint = new AttestationCheckpoint(db, runner);
    }

    // ---------------------------------------------------------------- rules

    /**
     * Whether the floor applies (owner, 2026-10-22: a harder topic above the minimum is a chance, not a risk): the test has
     * items from the minimum and above it, and every item from the minimum counts fully. Null — the test has no such mix
     * (the student is not ahead, the teacher chose no item from the minimum, or a test before the zones). The pace of the
     * student does not cap the grade any more.
     */
    static Boolean floor(List<Map<String, Object>> items, Map<String, Double> scores) {
        boolean minimum = false, above = false, met = true;
        for (var item : items) {
            Double score = scores.get(itemKey(item));
            if (score == null) continue;
            if (ZONE_ABOVE.equals(item.get("zone"))) above = true;
            else if (ZONE_MINIMUM.equals(item.get("zone"))) {
                minimum = true;
                met &= score >= 1;
            }
        }
        return minimum && above ? met : null;
    }

    /**
     * The suggested grade: by the points, at least FLOOR when the floor is met.
     */
    static int suggested(List<Map<String, Object>> items, List<Map<String, Object>> results, Map<?, ?> assessment) {
        int grade = grade(results, assessment);
        return Boolean.TRUE.equals(floor(items, scores(results, assessment))) ? Math.max(grade, FLOOR) : grade;
    }

    // Only new attestation reviews carry a total. Old reports keep their original verdicts until reassessed.
    private static Integer attestationPoints(Map<?, ?> assessment) {
        return assessment != null && "DONE".equals(assessment.get("status")) && assessment.get("attestationPoints") instanceof Number points
                ? points.intValue() : null;
    }

    static Map<String, Object> attestationReview(BoardAssessment review, Map<String, Object> result) {
        boolean passed = Boolean.TRUE.equals(result.get("passed"));
        boolean failedRun = result.get("console") instanceof Map<?, ?> console
                && Set.of("RUNTIME_ERROR", "COMPILE_ERROR", "LIMIT").contains(String.valueOf(console.get("status")));
        var criteria = new ArrayList<BoardAssessment.Criterion>();
        int total = 0;
        boolean working = false;
        for (var criterion : review.criteria()) {
            int points = criterion.points();
            if (passed) points = BoardAssessment.CRITERION_MAX.get(criterion.key());
            if ("execution".equals(criterion.key())) {
                if (!passed && failedRun) points = 0;
                working = points > 0;
            }
            total += points;
            criteria.add(new BoardAssessment.Criterion(criterion.key(), points, criterion.explanation()));
        }
        if (criteria.size() != BoardAssessment.CRITERION_MAX.size())
            throw new LlmUnavailableException("Неполный разбор критериев аттестации");
        if (!working) total = Math.min(total, 84);
        String verdict = total == 100 ? BoardAssessment.RIGHT : total > 0 ? BoardAssessment.PARTLY : "неверно";
        var items = review.items().stream().map(i -> new BoardAssessment.Item(i.item(), verdict, i.explanation())).toList();
        var view = new BoardAssessment(review.summary(), items, review.questions(), review.studentComment(), criteria).view();
        view.put("attestationPoints", total);
        return view;
    }

    /**
     * Per item of a checked test (in its order) the score: passed → 1; else the LLM's verdict (a DONE assessment) «верно» → 1
     * (e.g. the logic is right and only the format of the output differs), «частично верно» → 0.5; else 0. Without an
     * assessment — the grade by the checks alone.
     */
    static Map<String, Double> scores(List<Map<String, Object>> results, Map<?, ?> assessment) {
        Integer total = attestationPoints(assessment);
        if (total != null) return Map.of("code", total / 100.0);
        var llm = new HashMap<Object, Double>();
        if (assessment != null && "DONE".equals(assessment.get("status")) && assessment.get("items") instanceof List<?> verdicts)
            for (var v : verdicts)
                if (v instanceof Map<?, ?> m) {
                    if (BoardAssessment.RIGHT.equals(m.get("verdict"))) llm.put(m.get("item"), 1.0);
                    else if (BoardAssessment.PARTLY.equals(m.get("verdict"))) llm.put(m.get("item"), 0.5);
                }
        var scores = new LinkedHashMap<String, Double>();
        // A test of the first version (2026-10-15) may hold an «output» item: no kind of today, no score.
        for (var r : results)
            if (BoardItems.ALL.contains(r.get("kind")))
                scores.put(itemKey(r), Boolean.TRUE.equals(r.get("passed")) ? 1.0 : llm.getOrDefault(itemKey(r), 0.0));
        return scores;
    }

    static int grade(List<Map<String, Object>> results, Map<?, ?> assessment) {
        Integer total = attestationPoints(assessment);
        if (total != null) return total >= 85 ? 5 : total >= 60 ? 4 : total >= 20 ? 3 : 2;
        return BoardItems.grade(percent(results, scores(results, assessment)));
    }

    /**
     * The answer an item starts with: parsons — nothing placed, fix — the program with the bug, code — the starter.
     */
    private static Object initialAnswer(Map<String, Object> item) {
        return switch ((String) item.get("kind")) {
            case "parsons" -> List.of();
            case "fix" -> item.get("program");
            default -> item.get("starterCode") == null ? "" : item.get("starterCode");
        };
    }

    // ---------------------------------------------------------------- finishing on time

    /**
     * The device of a station's tests (board_tests.device = its SHA-256): the student's own browser sees them «elsewhere».
     */
    static String stationDevice(long station) {
        return "station:" + station;
    }

    private static Long station(Map<String, Object> t) {
        return t.get("station_id") instanceof Number n ? n.longValue() : null;
    }

    private static ApiError elsewhere() {
        return new ApiError("BOARD_TEST_ELSEWHERE", "Тест идёт на другом компьютере — у доски");
    }

    /**
     * The browser that started the test owns it (board_tests.device): another browser of the same student — e.g. his own PC
     * left open while he answers at the board — sees only that the test runs elsewhere and cannot save, run or finish it.
     */
    private static String deviceHash(String device) {
        return device == null || device.isBlank() ? null : Hashing.sha256(device.strip());
    }

    private static boolean elsewhere(Map<String, Object> t, String device) {
        return t.get("device") != null && !t.get("device").equals(deviceHash(device));
    }

    // ---------------------------------------------------------------- student

    private static void requireDevice(Map<String, Object> t, String device) {
        if (elsewhere(t, device)) throw elsewhere();
    }

    private static void requireCalled(Map<String, Object> t) {
        switch ((String) t.get("status")) {
            case "FINISHED" -> throw new ApiError("BOARD_TEST_FINISHED", "Тест уже сдан");
            case "CANCELLED" -> throw new ApiError("BOARD_CALL_CANCELLED", "Преподаватель отменил вызов");
            case "EXPIRED" ->
                    throw new ApiError("BOARD_CALL_EXPIRED", "Время вызова истекло — попроси преподавателя вызвать тебя снова");
            default -> {
            }
        }
    }

    private static Object firstNonNull(Object a, Object b) {
        return a != null ? a : b;
    }

    private static boolean visible(Map<String, Object> t) {
        return !(t.get("report_visible") instanceof Number n) || n.intValue() != 0;
    }

    private static ApiError over() {
        return new ApiError("BOARD_TEST_OVER", "Тест уже завершён");
    }

    /**
     * An answer typed on a screen built before the item was replaced (the body's revision is older than the item's
     * replacedRevision) belongs to the old task: it is dropped. A body without a revision (an older client) is taken as is.
     */
    private static boolean stale(Map<String, Object> item, Object seen) {
        return seen instanceof Number n && item.get("replacedRevision") instanceof Number replacedAt && n.intValue() < replacedAt.intValue();
    }

    static String itemKey(Map<String, Object> item) {
        return item.get("itemKey") instanceof String key ? key : (String) item.get("kind");
    }

    private static Map<String, Object> submitted(Map<String, Object> body, List<Map<String, Object>> items) {
        var answers = new HashMap<String, Object>();
        if (body == null) return answers;
        for (var key : body.keySet()) {
            if ("revision".equals(key)) continue;
            Object value = body.get(key);
            if (value == null) continue;
            var item = items.stream().filter(i -> key.equals(itemKey(i))).findFirst().orElse(null);
            if (item == null)
                throw new ApiError("INVALID_ANSWER", "В этом тесте нет такого задания: " + key);
            if (stale(item, body.get("revision"))) continue;
            if ("parsons".equals(item.get("kind"))) {
                if (!(value instanceof List<?> list))
                    throw new ApiError("INVALID_ANSWER", "parsons — список строк программы");
                var known = new HashSet<Object>();
                for (var line : lineList(item)) known.add(line.get("id"));
                var ids = new ArrayList<String>();
                for (Object v : list) {
                    if (!(v instanceof String lineId) || !known.contains(lineId))
                        throw new ApiError("INVALID_ANSWER", "Нет такой строки: " + v);
                    if (ids.contains(lineId))
                        throw new ApiError("INVALID_ANSWER", "Строка " + lineId + " поставлена дважды");
                    ids.add(lineId);
                }
                answers.put(key, ids);
            } else {
                if (!(value instanceof String text)) throw new ApiError("INVALID_ANSWER", key + " должен быть строкой");
                if (text.length() > ApiController.SOURCE_LIMIT)
                    throw new ApiError("ANSWER_TOO_LONG", "Код длиннее " + ApiController.SOURCE_LIMIT + " символов");
                answers.put(key, text);
            }
        }
        return answers;
    }

    /**
     * K topics of the minimum; above — the reached topics after them. Without anything reached and no plan: the course's first topic.
     */
    static Range range(List<String> course, int k, Set<String> reached) {
        var minimum = new ArrayList<>(course.subList(0, Math.min(k, course.size())));
        var above = course.subList(minimum.size(), course.size()).stream().filter(reached::contains).toList();
        if (minimum.isEmpty() && above.isEmpty() && !course.isEmpty()) minimum.add(course.getFirst());
        return new Range(minimum, above);
    }

    /**
     * K of the plan: ⌈total × (day − start) / (session − start)⌉, at least 1, all topics on and after the session day.
     */
    static int minimum(int total, LocalDate start, LocalDate session, LocalDate today) {
        if (total == 0) return 0;
        long span = session.toEpochDay() - start.toEpochDay(), passed = today.toEpochDay() - start.toEpochDay();
        if (passed >= span) return total;
        return (int) Math.max(1, Math.min(total, Math.ceilDiv(total * Math.max(0, passed), span)));
    }

    private static String topicsWord(int n) {
        int m = n % 100;
        return m >= 11 && m <= 14 ? "тем" : n % 10 == 1 ? "тема" : n % 10 >= 2 && n % 10 <= 4 ? "темы" : "тем";
    }

    // ---------------------------------------------------------------- board station

    private static Candidate candidate(java.sql.ResultSet rs) throws java.sql.SQLException {
        int d = rs.getInt(6);
        Integer difficulty = rs.wasNull() ? null : d;
        boolean curated = rs.getInt(7) == 1;
        String key = rs.getString(8);
        return new Candidate(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), difficulty, curated, key, rs.getString(9), rs.getString(10), rs.getString(11),
                             curated && key != null && key.matches("curated:[^:]+:.+") ? story(key) : null);
    }

    /**
     * «curated:<slug>:<n>» → «curated:<slug>:».
     */
    private static String story(String key) {
        return key.substring(0, key.indexOf(':', "curated:".length()) + 1);
    }

    private static boolean solved(Candidate c, Set<Long> tasks, Set<String> stories) {
        return c.story() == null ? tasks.contains(c.id()) : stories.contains(c.story());
    }

    private static Map<String, Object> failedCheck(String kind, String error) {
        var result = obj("kind", kind, "passed", false, "output", error, "outcome", null, "console", null, "unavailable", true);
        if ("parsons".equals(kind)) result.put("program", null);
        return result;
    }

    private static Map<String, Object> unavailable(String error) {
        return obj("status", "UNAVAILABLE", "summary", null, "items", List.of(), "questions", List.of(), "studentComment", null, "error", error);
    }

    /**
     * The time of an attestation: minutes > 0 (no upper limit — the teacher decides), ATTESTATION_MINUTES when absent.
     */
    private static int seconds(Object minutes) {
        if (minutes == null) return ATTESTATION_MINUTES * 60;
        if (!(minutes instanceof Number n) || !(n.doubleValue() > 0) || Double.isInfinite(n.doubleValue()) || n.doubleValue() * 60 > Integer.MAX_VALUE)
            throw new ApiError("INVALID_MINUTES", "minutes — число минут больше нуля");
        return (int) Math.max(1, Math.round(n.doubleValue() * 60));
    }

    private static void requireEditable(Map<String, Object> t) {
        if (!List.of("CALLED", "EXPIRED").contains(t.get("status")))
            throw new ApiError("BOARD_CALL_NOT_EDITABLE", "Тест уже начат — менять вызов поздно");
    }

    /**
     * The floor for the teacher: null — it does not apply; met — null until the test is checked.
     */
    private static Map<String, Object> floorView(List<Map<String, Object>> items, Map<String, Double> scores) {
        var all = new HashMap<String, Double>();
        for (var item : items) all.put(itemKey(item), 1.0);
        if (floor(items, all) == null) return null;
        return obj("grade", FLOOR, "met", scores == null ? null : floor(items, scores));
    }

    /**
     * The score table: per item its weight and score (0, 0.5, 1); the points, the maximum and the percent (one decimal).
     */
    private static Map<String, Object> score(List<Map<String, Object>> results, Map<?, ?> assessment) {
        Integer total = attestationPoints(assessment);
        if (total != null)
            return obj("points", total, "max", 100, "percent", total, "items",
                       List.of(obj("kind", "code", "itemKey", "code", "weight", 100, "score", total / 100.0)));
        var scores = scores(results, assessment);
        var items = new ArrayList<Map<String, Object>>();
        double points = 0;
        int max = 0;
        for (var result : results) {
            String kind = (String) result.get("kind");
            if (!BoardItems.ALL.contains(kind)) continue;
            String key = itemKey(result);
            int weight = BoardItems.kind(kind).weight();
            double value = scores.getOrDefault(key, 0.0);
            items.add(obj("kind", kind, "itemKey", key, "weight", weight, "score", value));
            points += weight * value;
            max += weight;
        }
        return obj("items", items, "points", points, "max", max, "percent", max == 0 ? 0.0 : Math.round(points / max * 1000) / 10.0);
    }

    private static double percent(List<Map<String, Object>> results, Map<String, Double> scores) {
        double points = 0;
        int max = 0;
        for (var result : results) {
            String kind = (String) result.get("kind");
            if (!BoardItems.ALL.contains(kind)) continue;
            int weight = BoardItems.kind(kind).weight();
            points += weight * scores.getOrDefault(itemKey(result), 0.0);
            max += weight;
        }
        return max == 0 ? 0 : points / max * 100;
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> lineList(Map<String, Object> item) {
        return item.get("lines") instanceof List<?> lines ? (List<Map<String, Object>>) lines : List.of();
    }

    private static String format(Map<String, Object> t) {
        return FORMAT_ATTESTATION.equals(t.get("format")) ? FORMAT_ATTESTATION : FORMAT_TEST;
    }

    private static boolean attestation(Map<String, Object> t) {
        return FORMAT_ATTESTATION.equals(t.get("format"));
    }

    private static String source(Map<String, Object> t) {
        return SOURCE_RANGE.equals(t.get("source")) || SOURCE_PACE.equals(t.get("source")) ? (String) t.get("source") : SOURCE_LEVEL;
    }

    private static int revision(Map<String, Object> t) {
        return t.get("items_revision") instanceof Number n ? n.intValue() : 0;
    }

    private static String iso(Instant at) {
        return PairWork.iso(at);
    }

    private static Instant instant(Object stored) {
        return Instant.parse((String) stored);
    }

    private static Instant later(Instant a, Instant b) {
        return a.isAfter(b) ? a : b;
    }

    private static String epoch(String column) {
        return "cast(strftime('%s'," + column + ") as integer)";
    }

    private static String in(int n) {
        return n == 0 ? "(null)" : "(" + String.join(",", Collections.nCopies(n, "?")) + ")";
    }

    private static Object[] concat(Object[]... parts) {
        var all = new ArrayList<Object>();
        for (var p : parts) all.addAll(Arrays.asList(p));
        return all.toArray();
    }

    private static Collator collator() {
        return Collator.getInstance(Locale.forLanguageTag("ru"));
    }

    private static Map<String, Object> obj(Object... entries) {
        var m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < entries.length; i += 2) m.put((String) entries[i], entries[i + 1]);
        return m;
    }

    @Override
    public void destroy() {
        background.shutdownNow();
    }

    /**
     * Tests run the background work in the calling thread (an in-memory SQLite with a shared cache does not wait for locks); null — the platform threads again.
     */
    void runBackgroundWorkWith(java.util.concurrent.Executor executor) {
        this.executor = executor == null ? background : executor;
    }

    /**
     * Expires calls whose time is over and finishes running tests past their end + GRACE with the last autosaved answers
     * (their checks run in the background); picks up checks and assessments a restart interrupted. Cheap when nothing is due.
     */
    void settle() {
        settle(now());
    }

    void settle(Instant now) {
        int expired = db.update("update board_tests set status='EXPIRED' where status='CALLED' and call_expires_at<?", iso(now));
        if (expired > 0) log.info("{} board call(s) expired", expired);
        for (long id : db.queryForList("select id from board_tests where status='STARTED' and paused_at is null and ends_at<?", Long.class, iso(now.minus(GRACE))))
            if (claimExpired(id, now)) {
                log.info("Board test {} finished by the server: its time is over", id);
                executor.execute(() -> check(id));
            }
        for (long id : db.queryForList("select id from board_tests where status='STARTED' and paused_at is null and checkpoint_status is null and checkpoint_at<?", Long.class, iso(now)))
            if (processing.add("checkpoint:" + id)) executor.execute(() -> {
                try {
                    checkpointDue(id);
                } finally {
                    processing.remove("checkpoint:" + id);
                }
            });
        for (long id : db.queryForList("select id from board_tests where status='FINISHED' and results_json is null", Long.class))
            if (!processing.contains("check:" + id)) executor.execute(() -> check(id));
        for (long id : db.queryForList("select id from board_tests where status='FINISHED' and results_json is not null and json_extract(assessment_json,'$.status')='PENDING'", Long.class))
            if (!processing.contains("assess:" + id)) executor.execute(() -> assess(id));
    }

    /**
     * STARTED → FINISHED with the given answers on top of the autosaved ones; false if another request finished it first.
     */
    private boolean claim(long id, Map<String, Object> answers, Instant now, Integer expectedRevision) {
        var set = answersUpdate(answers);
        var params = new ArrayList<Object>();
        params.add(iso(now));
        params.addAll(set.params());
        params.add(write(Map.of("status", "PENDING")));
        params.add(id);
        if (expectedRevision != null) params.add(expectedRevision);
        return db.update("update board_tests set status='FINISHED',finished_at=?,answers_json=" + set.sql() + ",assessment_json=? where id=? and status='STARTED'"
                + (expectedRevision != null ? " and paused_at is null and items_revision=?" : ""), params.toArray()) > 0;
    }
    /**
     * The checkpoint's deadline came (AttestationCheckpoint): the last autosaved code is checked; the first step done —
     * PASSED; not done and the code unchanged during the check — FAILED and the attestation finishes (checked as usual);
     * changed meanwhile — checked again. Piston down — UNAVAILABLE, the attestation goes on.
     */
    void checkpointDue(long id) {
        for (int attempt = 0; attempt < 3; attempt++) {
            var t = load(id);
            if (!"STARTED".equals(t.get("status")) || t.get("paused_at") != null || t.get("checkpoint_status") != null || t.get("checkpoint_at") == null) return;
            var item = items(t).stream().findFirst().orElse(null);
            if (item == null || !(item.get("taskId") instanceof Number task)) return;
            var result = checkpoint.check(Language.of(t.get("language")), task.longValue(), answers(t).get(itemKey(item)) instanceof String code ? code : null);
            if (!AttestationCheckpoint.FAILED.equals(result.status())) {
                if (db.update("update board_tests set checkpoint_status=? where id=? and status='STARTED' and checkpoint_status is null and checkpoint_at is ?", result.status(), id, t.get("checkpoint_at")) > 0)
                    log.info("Board test {}: checkpoint {}", id, result.status());
                return;
            }
            Instant now = now();
            if (db.update("update board_tests set checkpoint_status='FAILED' where id=? and status='STARTED' and paused_at is null and checkpoint_status is null and checkpoint_at is ? and answers_json is ? and items_revision=?",
                          id, t.get("checkpoint_at"), t.get("answers_json"), revision(t)) > 0) {
                if (claim(id, Map.of(), now, null)) {
                    log.info("Board test {} finished by the server: the first step was not done by the checkpoint", id);
                    check(id);
                }
                return;
            }
        }
    }

    private boolean claimExpired(long id, Instant now) {
        return db.update("update board_tests set status='FINISHED',finished_at=?,assessment_json=? where id=? and status='STARTED' and paused_at is null and ends_at<?",
                iso(now), write(Map.of("status", "PENDING")), id, iso(now.minus(GRACE))) > 0;
    }

    /**
     * The answers of a request body, validated against the test's items: code and fix — text; parsons — ids of the item's
     * lines, each at most once. A field of a kind the test does not have is an error; absent and null fields are left out.
     */

    /**
     * json_set over answers_json for the fields given (code, fix: text; parsons: the placed line ids); the others keep their saved value.
     */
    private JsonSet answersUpdate(Map<String, Object> answers) {
        var sql = new StringBuilder("json_set(coalesce(answers_json,'{}')");
        var params = new ArrayList<Object>();
        for (var key : answers.keySet()) {
            Object value = answers.get(key);
            if (value instanceof String text) {
                sql.append(",'$.").append(key).append("',?");
                params.add(text);
            } else if (value != null) {
                sql.append(",'$.").append(key).append("',json(?)");
                params.add(write(value));
            }
        }
        return new JsonSet(sql.append(")").toString(), params);
    }

    /**
     * GET /api/board/current: the student's active call and running test.
     */
    Map<String, Object> current(long user) {
        return current(user, null);
    }

    /** The student's view: the items as shown, the answers and the time — never the solution order, the extra line, the reference, the bug, checks, grades or the assessment. */

    Map<String, Object> current(long user, String device) {
        settle();
        var calls = db.queryForList("select id,called_at,call_expires_at,kinds,duration_seconds,format from board_tests where user_id=? and status='CALLED' order by id desc limit 1", user);
        var running = db.queryForList("select id from board_tests where user_id=? and status='STARTED' order by id desc limit 1", Long.class, user);
        var c = calls.isEmpty() ? null : calls.getFirst();
        var call = c == null ? null : obj("id", c.get("id"), "calledAt", c.get("called_at"), "expiresAt", c.get("call_expires_at"), "kinds", kinds(c), "durationSeconds", duration(c),
                                          "canStart", attestation(c) || studentStart(), "format", format(c));
        // The attestation the checkpoint ended a moment ago: the student's screen says why it is over.
        var stopped = db.queryForList("select id from board_tests where user_id=? and format=? and status='FINISHED' and checkpoint_status='FAILED' and finished_at>=? order by id desc limit 1",
                                      Long.class, user, FORMAT_ATTESTATION, iso(now().minus(ACTIVE_RECENT)));
        Map<String, Object> runningTest = null;
        if (!running.isEmpty()) { runningTest = load(running.getFirst()); claim(runningTest, device); }
        var view = obj("call", call, "test", runningTest == null ? null : studentView(runningTest, device));
        if (!stopped.isEmpty()) view.put("checkpointFailedTestId", stopped.getFirst());
        var cancelled = removedTest(0, user);
        if (cancelled != null) view.put("cancelledTestId", cancelled);
        return view;
    }

    /**
     * POST /api/board/tests/{id}/start: only the called student, while the call is active, and only when the teacher lets
     * students start from their own account (studentStart; else the test starts at a board station) — an attestation always
     * (the students answer at their own computers); the items are chosen now.
     */
    Map<String, Object> start(long user, long id) {
        return start(user, id, null);
    }

    // ---------------------------------------------------------------- items

    Map<String, Object> start(long user, long id, String device) {
        Instant now = now();
        settle(now);
        var t = own(user, id);
        if ("STARTED".equals(t.get("status"))) return studentView(t, device);
        requireCalled(t);
        if (!attestation(t) && !studentStart())
            throw new ApiError("BOARD_START_AT_STATION", "Тест начинается на компьютере у доски — подойди к нему");
        return studentView(begin(t, device, null, now), device);
    }

    /**
     * CALLED → STARTED: the items, the initial answers, the pace status, the browser (device) and the station (null — the
     * student's own account). The update requires the kinds, the source and the time read here, so a teacher's edit of the
     * call in between is never lost: the items are chosen again (once). A station starts only while no other test runs at it.
     */
    private Map<String, Object> begin(Map<String, Object> t, String device, Long station, Instant now) {
        long id = ((Number) t.get("id")).longValue(), user = ((Number) t.get("user_id")).longValue();
        for (int attempt = 0; ; attempt++) {
            Language lang = Language.of(t.get("language"));
            var selected = selection(t);
            var items = selected != null && selected.get("taskId") instanceof Number task ? List.of(BoardTaskBank.item(db, lang, task.longValue()))
                    : attestation(t) ? List.of(attestationItem(user, lang, (String) t.get("group_name"), now, Set.of()))
                    : chooseItems(user, lang, kinds(t), selectionMinimum(t, lang, now), now, new HashMap<>(), new HashSet<>(), new HashSet<>(), selectedTopics(t), selection(t) != null);
            String pace = paceStatus(user, lang, now);
            var answers = new LinkedHashMap<String, Object>();
            for (var item : items) answers.put((String) item.get("kind"), initialAnswer(item));
            Instant startedAt = now(), endsAt = startedAt.plusSeconds(duration(t));
            Instant deadline = attestation(t) ? checkpoint.deadline(items.getFirst().get("taskId"), startedAt, endsAt) : null;
            var params = new ArrayList<Object>(Arrays.asList(iso(startedAt), iso(endsAt), write(items), write(answers), pace, deviceHash(device), station, station, iso(startedAt), deadline == null ? null : iso(deadline),
                                                             id, iso(now), t.get("kinds"), t.get("source"), t.get("duration_seconds")));
            if (station != null) params.add(station);
            int started = db.update("update board_tests set status='STARTED',started_at=?,ends_at=?,items_json=?,answers_json=?,runs_json='[]',pace_status=?,device=?,station_id=?,station_name=(select name from board_stations where id=?),"
                                            + "progress_at=?,checkpoint_at=?,checkpoint_status=null "
                                            + "where id=? and status='CALLED' and call_expires_at>=? and kinds is ? and source is ? and duration_seconds is ?"
                                            + (station == null ? "" : " and not exists(select 1 from board_tests x where x.station_id=? and x.status='STARTED')"), params.toArray());
            var after = load(id);
            var tasks = items.stream().map(i -> i.get("kind") + " " + i.get("taskId")).toList();
            if (started > 0) {
                if (station == null)
                    log.info("Board test {} started by student {}: tasks {}, pace {}", id, user, tasks, pace);
                else
                    log.info("Board test {} started at station {} for student {}: tasks {}, pace {}", id, station, user, tasks, pace);
                return after;
            }
            if ("STARTED".equals(after.get("status"))) {
                if (station != null && !station.equals(station(after))) throw elsewhere();
                return after;
            }
            requireCalled(after);
            if (station != null && busy(station))
                throw new ApiError("BOARD_STATION_BUSY", "На этом компьютере уже идёт тест");
            if (attempt > 0)
                throw new ApiError("BOARD_CALL_CHANGED", "Вызов только что изменился — начни тест ещё раз");
            log.info("Board test {}: the call changed while starting, choosing the items again", id);
            t = after;
        }
    }

    /**
     * Whether students may start their test from their own account (app_settings board_student_start; off by default).
     */
    boolean studentStart() {
        return db.queryForList("select value from app_settings where key=?", String.class, STUDENT_START_KEY).stream().anyMatch("true"::equals);
    }

    /**
     * GET /api/admin/board/settings.
     */
    Map<String, Object> settings() {
        var variant = attestationVariant();
        return obj("studentStart", studentStart(), "attestationVariant", variant == null ? null : variant.id(), "attestationVariants",
                   AttestationVariants.ALL.stream().map(v -> obj("id", v.id(), "title", v.title())).toList(), "practiceAttestationDurationMinutes",
                   AttestationPractice.minutes(db));
    }

    /**
     * The attestation the teacher holds (owner, 2026-12-13: a choice of the few attestations instead of a plan date); null —
     * none chosen: the task by the plan of the attestation's own day, «Зачёт» excluded.
     */
    AttestationVariants.Variant attestationVariant() {
        for (String key : List.of(ATTESTATION_VARIANT_KEY, ATTESTATION_PLAN_KEY)) {
            var rows = db.queryForList("select value from app_settings where key=?", String.class, key);
            if (!rows.isEmpty()) return AttestationVariants.get(rows.getFirst());
        }
        return null;
    }

    /**
     * PUT /api/admin/board/settings {studentStart?: boolean, attestationVariant?: id of AttestationVariants | null, practiceAttestationDurationMinutes?: positive integer}: only the fields
     * present (at least one).
     */
    Map<String, Object> saveSettings(long admin, Map<String, Object> body) {
        if (body == null || !body.containsKey("studentStart") && !body.containsKey("attestationVariant") && !body.containsKey("practiceAttestationDurationMinutes"))
            throw new ApiError("INVALID_SETTINGS", "Укажите хотя бы одну настройку");
        if (body.containsKey("practiceAttestationDurationMinutes")) {
            Object value = body.get("practiceAttestationDurationMinutes");
            if (!(value instanceof Integer minutes) || minutes <= 0)
                throw new ApiError("INVALID_SETTINGS", "practiceAttestationDurationMinutes — положительное целое число");
        }
        if (body.containsKey("studentStart")) {
            if (!(body.get("studentStart") instanceof Boolean on))
                throw new ApiError("INVALID_SETTINGS", "studentStart — true или false");
            db.update("insert into app_settings(key,value) values(?,?) on conflict(key) do update set value=excluded.value", STUDENT_START_KEY, on.toString());
            log.info("Board settings changed by admin {}: students start from their own account {}", admin, on);
        }
        if (body.containsKey("attestationVariant")) {
            Object value = body.get("attestationVariant");
            var variant = value instanceof String id ? AttestationVariants.get(id) : null;
            if (value != null && variant == null)
                throw new ApiError("INVALID_SETTINGS", "attestationVariant — одна из аттестаций курса или null");
            db.update("delete from app_settings where key=?", ATTESTATION_PLAN_KEY);
            if (variant == null) db.update("delete from app_settings where key=?", ATTESTATION_VARIANT_KEY);
            else
                db.update("insert into app_settings(key,value) values(?,?) on conflict(key) do update set value=excluded.value", ATTESTATION_VARIANT_KEY, variant.id());
            log.info("Board settings changed by admin {}: attestation {}", admin, variant == null ? "by the plan of its day" : variant.title());
        }
        if (body.containsKey("practiceAttestationDurationMinutes"))
            db.update("insert into app_settings(key,value) values(?,?) on conflict(key) do update set value=excluded.value", AttestationPractice.MINUTES_KEY, body.get("practiceAttestationDurationMinutes").toString());
        return settings();
    }

    /**
     * GET /api/station/current: every active call (newest first) — the student whose name it is starts it here — and the
     * test running at this station (the newest), as the student sees it, with his name.
     */
    Map<String, Object> stationCurrent(Map<String, Object> station) {
        Instant now = now();
        settle(now);
        var calls = db.queryForList("select b.*,u.display_name from board_tests b join users u on u.id=b.user_id where b.status='CALLED' and b.call_expires_at>=? order by b.called_at desc,b.id desc", iso(now)).stream()
                .map(c -> obj("id", c.get("id"), "displayName", c.get("display_name"), "group", c.get("group_name"), "language", c.get("language"), "kinds", kinds(c), "durationSeconds", duration(c),
                              "calledAt", c.get("called_at"), "expiresAt", c.get("call_expires_at"), "canStart", true, "format", format(c))).toList();
        var running = db.queryForList("select id from board_tests where station_id=? and status='STARTED' order by id desc limit 1", Long.class, station.get("id"));
        var view = obj("station", station, "now", iso(now), "calls", calls, "test", running.isEmpty() ? null : stationView(load(running.getFirst())));
        var cancelled = removedTest(1, station.get("id"));
        if (cancelled != null) view.put("cancelledTestId", cancelled);
        return view;
    }

    /**
     * POST /api/station/tests/{id}/start: a call started at this station for its student; refused while another test runs here.
     */
    Map<String, Object> stationStart(long station, long id) {
        Instant now = now();
        settle(now);
        var t = load(id);
        LogContext.student(t.get("user_id"), t.get("login"));
        if ("STARTED".equals(t.get("status"))) {
            if (Long.valueOf(station).equals(station(t))) return stationView(t);
            throw elsewhere();
        }
        requireCalled(t);
        if (busy(station)) throw new ApiError("BOARD_STATION_BUSY", "На этом компьютере уже идёт тест");
        return stationView(begin(t, stationDevice(station), station, now));
    }

    /**
     * The student of a test started at this station; any other test is «not found» to it.
     */
    long stationUser(long station, long id) {
        var t = load(id);
        if (!Long.valueOf(station).equals(station(t)))
            throw new NotFoundError("BOARD_TEST_NOT_FOUND", "Тест не найден");
        LogContext.student(t.get("user_id"), t.get("login"));
        return ((Number) t.get("user_id")).longValue();
    }

    Map<String, Object> stationAnswers(long station, long id, Map<String, Object> body) {
        return saveAnswers(stationUser(station, id), id, body, stationDevice(station));
    }

    Map<String, Object> stationFinish(long station, long id, Map<String, Object> body) {
        return finish(stationUser(station, id), id, body, stationDevice(station));
    }

    private Map<String, Object> stationView(Map<String, Object> t) {
        var view = studentView(t);
        view.put("displayName", t.get("display_name"));
        return view;
    }

    private boolean busy(long station) {
        return count("select count(*) from board_tests where station_id=? and status='STARTED'", station) > 0;
    }

    // ---------------------------------------------------------------- attestation

    /**
     * PUT /api/board/tests/{id}/answers: autosave, while the test runs (its end + GRACE).
     */
    Map<String, Object> saveAnswers(long user, long id, Map<String, Object> body) {
        return saveAnswers(user, id, body, null);
    }

    Map<String, Object> saveAnswers(long user, long id, Map<String, Object> body, String device) {
        Instant now = now();
        settle(now);
        var t = own(user, id);
        claim(t, device);
        requireDevice(t, device);
        requireRunning(t, now);
        // Let an in-flight draft arrive just after pause, using the same grace as expiry.
        if (t.get("paused_at") != null && now.isAfter(instant(t.get("paused_at")).plus(GRACE)))
            throw new ApiError("BOARD_TEST_PAUSED", "Тест на паузе");
        var set = answersUpdate(submitted(body, items(t)));
        var params = new ArrayList<Object>(set.params());
        params.addAll(set.params());
        params.add(iso(now));
        params.add(id);
        // progress_at: the last change of the answers, for the teacher's «не продвигается» (AttestationCheckpoint.STALL).
        if (db.update("update board_tests set answers_json=" + set.sql() + ",progress_at=case when answers_json is not " + set.sql() + " then ? else progress_at end where id=? and status='STARTED'", params.toArray()) == 0)
            throw over();
        return obj("savedAt", iso(now));
    }

    /**
     * POST /api/board/tests/{id}/run: «Запустить» for the code or fix item — the console, recorded in the test's runs with its item; that answer is saved too.
     */
    Map<String, Object> run(long user, long id, Object item, String code) {
        return run(user, id, item, code, null);
    }

    Map<String, Object> run(long user, long id, Object item, String code, String device) {
        return run(user, id, item, code, device, null, "");
    }

    /**
     * revision: the screen's revision of the test; a run of a replaced item's old code is shown but not saved as the answer.
     */
    Map<String, Object> run(long user, long id, Object item, String code, String device, Object revision, String stdin) {
        Instant now = now();
        settle(now);
        var t = own(user, id);
        claim(t, device);
        requireDevice(t, device);
        requireRunning(t, now);
        if (t.get("paused_at") != null) throw new ApiError("BOARD_TEST_PAUSED", "Тест на паузе");
        String key = item == null ? "code" : item instanceof String s ? s : "";
        var selectedItem = items(t).stream().filter(i -> key.equals(itemKey(i))).findFirst().orElse(null);
        if (selectedItem == null || !List.of("code", "fix").contains(selectedItem.get("kind")))
            throw new ApiError("INVALID_ITEM", "Запускать можно только код заданий этого теста «Исправь ошибку» и «Напиши код»");
        String kind = (String) selectedItem.get("kind");
        boolean stale = stale(selectedItem, revision);
        // Only the same task and replacement generation may receive this run; appending another item is harmless.
        String sameItem = " and exists (select 1 from json_each(board_tests.items_json) i where coalesce(json_extract(i.value,'$.itemKey'),json_extract(i.value,'$.kind'))=? and json_extract(i.value,'$.taskId')=? and coalesce(json_extract(i.value,'$.replacedRevision'),-1)=? and json_extract(i.value,'$.removedRevision') is null)";
        Object taskId = selectedItem.get("taskId");
        int replacedRevision = selectedItem.get("replacedRevision") instanceof Number n ? n.intValue() : -1;
        if (!stale)
            db.update("update board_tests set answers_json=json_set(coalesce(answers_json,'{}'),'$." + key + "',?),"
                    + "progress_at=case when json_extract(answers_json,'$." + key + "') is not ? then ? else progress_at end "
                    + "where id=? and status='STARTED' and paused_at is null" + sameItem, code, code, iso(now), id, key, taskId, replacedRevision);
        Language lang = Language.of(t.get("language"));
        long started = System.nanoTime();
        // The attestation's checkpoint while pending: the first step of this code, alongside the console run.
        boolean pending = !stale && attestation(t) && t.get("checkpoint_at") != null && t.get("checkpoint_status") == null && taskId instanceof Number;
        var step = pending ? CompletableFuture.supplyAsync(() -> checkpoint.check(lang, ((Number) taskId).longValue(), code), background) : null;
        var console = runner.console(lang, code, stdin);
        log.info("Board test {} console run ({}, {}): {} in {} ms", id, lang, kind, console.status(), (System.nanoTime() - started) / 1_000_000);
        if (stale) log.info("Board test {}: a run of the replaced {} item, not saved as the answer", id, kind);
        else
            db.update("update board_tests set runs_json=json_insert(coalesce(runs_json,'[]'),'$[#]',json(?)) where id=? and status='STARTED'" + sameItem,
                      write(obj("at", iso(now), "item", key, "code", code, "console", console.view())), id, key, taskId, replacedRevision);
        if (step == null) return obj("console", console.view());
        AttestationCheckpoint.Result result;
        try {
            result = step.join();
        } catch (RuntimeException e) {
            log.warn("Board test {}: the first step could not be checked: {}", id, e.toString());
            result = new AttestationCheckpoint.Result(AttestationCheckpoint.UNAVAILABLE, null);
        }
        if (result.passed() && db.update("update board_tests set checkpoint_status='PASSED' where id=? and status='STARTED' and checkpoint_status is null" + sameItem, id, key, taskId, replacedRevision) > 0)
            log.info("Board test {}: checkpoint passed", id);
        var view = AttestationCheckpoint.view(load(id));
        if (view != null && !result.passed()) view.put("message", result.message());
        return obj("console", console.view(), "checkpoint", view);
    }

    /**
     * POST /api/board/tests/{id}/finish: the final answers (inside the time) and the checks now; the LLM later.
     */
    Map<String, Object> finish(long user, long id, Map<String, Object> body) {
        return finish(user, id, body, null);
    }

    Map<String, Object> finish(long user, long id, Map<String, Object> body, String device) {
        Instant now = now();
        settle(now);
        var t = own(user, id);
        claim(t, device);
        requireDevice(t, device);
        if ("STARTED".equals(t.get("status"))) {
            if (t.get("paused_at") != null) throw new ApiError("BOARD_TEST_PAUSED", "Тест на паузе");
            Object clientRevision = body == null ? null : body.get("revision");
            if (clientRevision instanceof Number seen ? seen.intValue() != revision(t) : revision(t) != 0)
                throw new ApiError("BOARD_TEST_CHANGED", "Тест изменился — обнови задания перед завершением");
            var answers = submitted(body, items(t));
            if (now.isAfter(instant(t.get("ends_at")).plus(GRACE))) answers = Map.of();
            if (claim(id, answers, now, revision(t))) {
                log.info("Board test {} finished by the student", id);
                check(id);
            } else {
                var after = own(user, id);
                if ("STARTED".equals(after.get("status"))) {
                    if (after.get("paused_at") != null) throw new ApiError("BOARD_TEST_PAUSED", "Тест на паузе");
                    throw new ApiError("BOARD_TEST_CHANGED", "Тест изменился — обнови задания перед завершением");
                }
            }
        } else if (!"FINISHED".equals(t.get("status"))) throw new ApiError("BOARD_TEST_NOT_STARTED", "Тест не начат");
        return obj("finished", true);
    }

    /**
     * GET /api/board/grades: the student's graded tests — the date (Moscow), the final grade, the comment and, when the
     * teacher shows it, the report (studentReport).
     */
    Map<String, Object> studentGrades(long user, Language lang) {
        return obj("grades", db.queryForList("select * from board_tests where user_id=? and language=? and final_grade is not null order by called_at desc,id desc", user, lang.name()).stream()
                .map(t -> {
                    t.put("assessment", t.get("assessment_json") == null ? null : read((String) t.get("assessment_json"), new TypeReference<LinkedHashMap<String, Object>>() {
                    }));
                    return obj("id", t.get("id"), "date", instant(firstNonNull(t.get("started_at"), t.get("called_at"))).atZone(PairWork.MOSCOW).toLocalDate().toString(), "grade", t.get("final_grade"),
                               "comment", t.get("comment"), "report", visible(t) ? studentReport(t) : null, "format", format(t));
                }).toList());
    }

    /**
     * What the student may see of his test: per item (of today's kinds) the title, the statement, his own answer (the
     * assembled program for parsons), the verdict as in the score (passed or the LLM's «верно» → «верно», «частично верно»,
     * else «не верно»), the check message as a lesson shows it (a public example — expected/got, a hidden case — only its
     * number) and whether the extra line was used. Never the reference, the order of the solution, the bug, the LLM's
     * explanations or the points: the bank stories may still come up in his lessons and in his classmates' tests.
     */
    private List<Map<String, Object>> studentReport(Map<String, Object> t) {
        if (t.get("results_json") == null || t.get("items_json") == null) return List.of();
        var raw = results(t);
        var results = counted(t, raw);
        var scores = scores(results, countedAssessment(t, (Map<?, ?>) t.get("assessment")));
        var answers = answers(t);
        var acceptedKeys = accepted(t);
        var report = new ArrayList<Map<String, Object>>();
        for (var item : items(t)) {
            String kind = (String) item.get("kind");
            if (!BoardItems.ALL.contains(kind)) continue;
            String key = itemKey(item);
            // The real check outcome: an item the teacher accepted is shown as «засчитано преподавателем», not as passed checks.
            var result = raw.stream().filter(r -> key.equals(itemKey(r))).findFirst().orElse(Map.of());
            double score = scores.getOrDefault(key, 0.0);
            Object answer = answers.get(key);
            String code;
            Boolean extraUsed = null;
            if ("parsons".equals(kind)) {
                var texts = new HashMap<Object, String>();
                for (var line : lineList(item)) texts.put(line.get("id"), (String) line.get("text"));
                var placed = answer instanceof List<?> ids ? ids.stream().filter(texts::containsKey).toList() : List.of();
                code = placed.isEmpty() ? null : BoardItems.assemble((String) item.get("before"), placed.stream().map(texts::get).toList(), (String) item.get("after"));
                if (item.get("extraLineId") != null) extraUsed = placed.contains(item.get("extraLineId"));
            } else code = answer instanceof String text && !text.isBlank() ? text : null;
            report.add(obj("kind", kind, "itemKey", key, "title", translations.cachedText((String) item.get("title"), "task-title"), "statement", translations.cachedBoardStatement((String) item.get("statement"), item.get("taskId")), "language", item.get("language"), "answer", code,
                           "verdict", score >= 1 ? BoardAssessment.RIGHT : score > 0 ? BoardAssessment.PARTLY : "неверно", "passed", Boolean.TRUE.equals(result.get("passed")),
                           "check", result.get("output"), "extraUsed", extraUsed, "accepted", acceptedKeys.contains(key) && !Boolean.TRUE.equals(result.get("passed"))));
        }
        return report;
    }

    private void requireRunning(Map<String, Object> t, Instant now) {
        if (!"STARTED".equals(t.get("status"))) throw over();
        if (t.get("paused_at") == null && now.isAfter(instant(t.get("ends_at")).plus(GRACE)))
            throw new ApiError("BOARD_TEST_OVER", "Время теста вышло");
    }

    /**
     * Another browser than the one that started the test gets only {id, status, startedAt, endsAt, now, elsewhere: true}.
     */
    private Map<String, Object> studentView(Map<String, Object> t, String device) {
        if (elsewhere(t, device))
            return obj("id", t.get("id"), "status", t.get("status"), "startedAt", t.get("started_at"), "endsAt", t.get("ends_at"), "pausedAt", t.get("paused_at"), "now", iso(now()), "elsewhere", true, "format", format(t));
        return studentView(t);
    }

    private Map<String, Object> studentView(Map<String, Object> t) {
        var items = new ArrayList<Map<String, Object>>();
        var answers = answers(t);
        var shown = new LinkedHashMap<String, Object>();
        for (var item : items(t)) {
            String kind = (String) item.get("kind");
            String key = itemKey(item);
            var title = translations.cachedTextResult((String) item.get("title"), "task-title");
            var statement = translations.cachedBoardStatementResult((String) item.get("statement"), item.get("taskId"));
            var view = obj("kind", kind, "itemKey", key, "title", title.text(), "statement", statement.text(), "language", item.get("language"));
            if ("pending".equals(title.status()) || "pending".equals(statement.status())) view.put("translationStatus", "pending");
            else if (title.status() != null || statement.status() != null) view.put("translationStatus", "unavailable");
            if (item.get("replacedRevision") != null) view.put("replacedRevision", item.get("replacedRevision"));
            switch (kind) {
                case "parsons" -> {
                    view.put("before", item.get("before"));
                    view.put("after", item.get("after"));
                    view.put("lines", lineList(item).stream().map(l -> obj("id", l.get("id"), "text", l.get("text"))).toList());
                    view.put("extraLines", item.get("extraLines"));
                }
                case "fix" -> view.put("program", item.get("program"));
                default -> {
                    view.put("starterCode", item.get("starterCode"));
                    if (item.get("bankTask") != null) view.put("bankTask", true);
                }
            }
            items.add(view);
            shown.put(key, answers.get(key));
        }
        var view = obj("id", t.get("id"), "status", t.get("status"), "startedAt", t.get("started_at"), "endsAt", t.get("ends_at"), "pausedAt", t.get("paused_at"), "now", iso(now()), "durationSeconds", duration(t),
                   "items", items, "answers", shown, "revision", revision(t), "format", format(t),
                   "contentLocale", ContentTranslations.locale(org.springframework.context.i18n.LocaleContextHolder.getLocale()));
        if (attestation(t)) view.put("checkpoint", AttestationCheckpoint.view(t));
        return view;
    }

    /**
     * The items of the chosen kinds, in the canonical order, from one range of topics (owner, 2026-10-22): from the minimum
     * for today (the first K topics of the course by the group's plan line, pacePlan; empty without a plan) up to the
     * student's farthest topic (passed by practice or confirmed by the diagnostic) — never beyond max(K, that topic).
     * A student ahead of the minimum: code — his topics above the minimum, the farthest first; fix — his topics above the
     * minimum, from the middle of the range; parsons — the minimum (its last topics first). A student at or below the
     * minimum: everything from the minimum, its last topics first (parsons: an earlier one). Each item remembers its zone.
     * Regular tasks only, so a hard-mode student gets the same kind of test; no task or story twice in a test.
     */
    private List<Map<String, Object>> chooseItems(long user, Language lang, List<String> kinds, List<String> minimum, Instant now) {
        return chooseItems(user, lang, kinds, minimum, now, new HashMap<>(), new HashSet<>(), new HashSet<>(), null, false);
    }

    /**
     * chosen, usedTasks, usedStories — what the test already holds (replaceItem): the new items avoid them and order their topics by them.
     */
    private List<Map<String, Object>> chooseItems(long user, Language lang, List<String> kinds, List<String> minimum, Instant now,
                                                  Map<String, Fit> chosen, Set<Long> usedTasks, Set<String> usedStories, List<String> selected, boolean limitedToPlan) {
        var course = db.queryForList("select code from skills where language=? order by block_no,sort_order,code", String.class, lang.name());
        Set<String> reached = new HashSet<>(db.queryForList("select p.skill_code from student_skills p join skills s on s.code=p.skill_code where p.user_id=? and s.language=? and (p.completed_iterations>=1 or p.mastered=1)", String.class, user, lang.name()));
        reached.addAll(db.queryForList("select s.code from diagnostic_skill_results d join skills s on s.code=d.skill_code where d.user_id=? and d.confirmed=1 and s.language=?", String.class, user, lang.name()));
        Set<Long> solvedTasks = new HashSet<>(db.queryForList("select task_id from successful_task_credit where user_id=?", Long.class, user));
        Set<String> solvedStories = new HashSet<>();
        for (String key : db.queryForList("select t.external_key from successful_task_credit c join tasks t on t.id=c.task_id where c.user_id=? and t.source='CURATED' and t.external_key like 'curated:%:%'", String.class, user))
            solvedStories.add(story(key));
        Map<String, List<Candidate>> byTopic = new HashMap<>();
        for (var c : db.query("select t.id,ts.skill_code,t.title,t.statement,t.starter_code,t.difficulty,t.source='CURATED',t.external_key,t.reference_code,t.wrong_json,t.goal_json from tasks t join task_target_skills ts on ts.task_id=t.id "
                                      + "where t.language=? and t.active=1 and t.mode='NORMAL' and coalesce(t.goal_json,'') not like '%IO_BEHAVIOR%'", (rs, i) -> candidate(rs), lang.name()))
            byTopic.computeIfAbsent(c.skill(), k -> new ArrayList<>()).add(c);

        var range = selected != null ? new Range(selected, List.of()) : limitedToPlan ? new Range(minimum, List.of()) : range(course, minimum.size(), reached);
        // The heaviest item first: code takes its topic, fix and parsons prefer other topics.
        for (String kind : List.of("code", "fix", "parsons"))
            if (kinds.contains(kind) && !chosen.containsKey(kind)) {
                var taken = chosen.values().stream().map(f -> f.task().skill()).toList();
                chosen.put(kind, pick(lang, kind, range.order(kind, taken, random), byTopic, solvedTasks, solvedStories, usedTasks, usedStories));
            }
        var items = itemsOf(lang, kinds, chosen);
        for (var item : items)
            item.put("zone", minimum.contains((String) item.get("skillCode")) ? ZONE_MINIMUM : ZONE_ABOVE);
        return items;
    }

    Map<String, Object> topicOptions(String group, String language, String date) {
        String name = existingGroup(group);
        Language lang = course(name, language);
        LocalDate day = parseSelectionDate(date);
        var plan = pacePlan(name, lang, day == null ? ProgressAnalytics.day(now()) : day);
        var topics = db.queryForList("select code,title,block_no blockNo from skills where language=? order by block_no,sort_order,code", lang.name());
        return obj("topics", topics, "planTopics", plan == null ? null : plan.topics());
    }

    private LocalDate parseSelectionDate(Object value) {
        if (value == null || "".equals(value)) return null;
        try { return LocalDate.parse((String) value); }
        catch (RuntimeException e) { throw new ApiError("INVALID_DATE", "Неверная дата плана"); }
    }

    private Map<String, Object> validateSelection(Map<String, Object> body, Language lang, String group) {
        LocalDate day = parseSelectionDate(body.get("planDate"));
        Object raw = body.get("topicCodes");
        if (day == null && raw == null) return null;
        List<String> topics = null;
        if (raw != null) {
            if (!(raw instanceof List<?> list) || list.isEmpty() || list.stream().anyMatch(x -> !(x instanceof String)))
                throw new ApiError("INVALID_TOPICS", "Выбери хотя бы одну тему");
            var requested = new HashSet<>(((List<?>) raw).stream().map(String.class::cast).toList());
            var course = db.queryForList("select code from skills where language=? order by block_no,sort_order,code", String.class, lang.name());
            if (!course.containsAll(requested)) throw new ApiError("INVALID_TOPICS", "Неизвестная тема курса");
            topics = course.stream().filter(requested::contains).toList();
        }
        var plan = pacePlan(group, lang, day == null ? ProgressAnalytics.day(now()) : day);
        if (day != null && plan == null) throw new ApiError("INVALID_DATE", "Для группы нет календарного плана");
        return obj("minimum", plan == null ? List.of() : plan.topics(), "date", day == null ? null : day.toString(), "topics", topics);
    }

    private Map<String, Object> selection(Map<String, Object> test) {
        return test.get("selection_json") == null ? null : read((String) test.get("selection_json"), new TypeReference<LinkedHashMap<String, Object>>() {});
    }

    @SuppressWarnings("unchecked")
    private List<String> selectedTopics(Map<String, Object> test) {
        var selected = selection(test);
        return selected == null ? null : (List<String>) selected.get("topics");
    }

    @SuppressWarnings("unchecked")
    private List<String> selectionMinimum(Map<String, Object> test, Language lang, Instant now) {
        var selection = selection(test);
        return selection == null || selection.get("minimum") == null ? minimumTopics((String) test.get("group_name"), lang, now) : (List<String>) selection.get("minimum");
    }

    PacePlan pacePlan(String group, Language lang, Instant now) {
        return pacePlan(group, lang, ProgressAnalytics.day(now));
    }

    PacePlan pacePlan(String group, Language lang, LocalDate day) {
        var plan = analytics.plan(group, lang);
        if (plan == null) return null;
        var course = db.queryForList("select code from skills where language=? order by block_no,sort_order,code", String.class, lang.name());
        return new PacePlan(course.subList(0, minimum(course.size(), plan.start(), plan.session(), day)), course.size(), plan.start(), plan.session());
    }

    /**
     * The plan an attestation covers: the group's plan line on the day of the chosen attestation (attestationVariant), on its
     * own day when none is chosen; «Зачёт» covers the whole course (null, as without a plan).
     */
    private PacePlan attestationPlan(String group, Language lang, Instant now) {
        var variant = attestationVariant();
        if (variant != null && variant.day() == null) return null;
        return pacePlan(group, lang, variant == null ? ProgressAnalytics.day(now) : variant.day());
    }

    /**
     * The minimum for today of a group; empty without a plan (no session date or no lessons of the group in the course).
     */
    List<String> minimumTopics(String group, Language lang, Instant now) {
        var plan = pacePlan(group, lang, now);
        return plan == null ? List.of() : plan.topics();
    }

    // ---------------------------------------------------------------- checks and assessment

    /**
     * The pool tasks an attestation may give, never one of exclude. With a chosen attestation (attestationVariant): its own
     * tasks, and with a group plan only its highest level within the plan on the attestation's day (its lowest when the plan
     * is below them all; «Зачёт» has one level); without a plan every level. Without a choice: the tasks whose topic is within
     * the plan of today (K topics; without a plan the whole course), «Зачёт» excluded.
     */
    private List<Option> attestationOptions(Language lang, String group, Instant now, Set<Long> exclude) {
        var course = db.queryForList("select code from skills where language=? order by block_no,sort_order,code", String.class, lang.name());
        var variant = attestationVariant();
        var plan = attestationPlan(group, lang, now);
        int k = plan == null ? course.size() : plan.topics().size();
        var options = new ArrayList<Option>();
        db.query("select t.id,ts.skill_code,t.title,t.statement,t.starter_code,t.reference_code,t.external_key from tasks t join task_target_skills ts on ts.task_id=t.id where t.language=? and t.active=1 and t.mode=?",
                 (RowCallbackHandler) rs -> {
                     int at = course.indexOf(rs.getString(2));
                     String of = AttestationVariants.of(rs.getString(7));
                     boolean fits = variant == null ? at < k && !AttestationVariants.ZACHET.equals(of) : variant.id().equals(of);
                     if (at >= 0 && fits && !exclude.contains(rs.getLong(1)))
                         options.add(new Option(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getString(5), rs.getString(6), rs.getString(7), at + 1));
                 }, lang.name(), AttestationBank.ATTESTATION.mode());
        if (variant == null || plan == null) return options;
        var levels = new TreeSet<Integer>();
        options.forEach(o -> levels.add(o.covers()));
        Integer level = levels.isEmpty() ? null : levels.floor(k) != null ? levels.floor(k) : levels.first();
        return options.stream().filter(o -> Objects.equals(o.covers(), level)).toList();
    }

    private ApiError noAttestationTask(Language lang, String group, Instant now, boolean other) {
        var variant = attestationVariant();
        if (variant != null)
            return new ApiError("NO_ATTESTATION_TASK", (other ? "Других задач аттестации «" : "Нет задач аттестации «") + variant.title() + "» для курса " + lang.title);
        var plan = attestationPlan(group, lang, now);
        String scope = plan == null ? "этого курса" : "темы плана (" + plan.topics().size() + " " + topicsWord(plan.topics().size()) + (plan.topics().isEmpty() ? "" : ", до «" + titleOf(plan.topics().getLast()) + "»") + ")";
        return new ApiError("NO_ATTESTATION_TASK", other ? "Других задач аттестации на " + scope + " нет" : "Нет задачи аттестации на " + scope + " — нужны новые задачи");
    }

    /**
     * The item of an attestation (owner, 2026-10-27: all topics of the plan, completely different stories for students called
     * together): of the options, a task this student never had first, then one nobody is solving right now, then the one
     * covering most of the plan, then the one the group had least; random among equals. A «Напиши код» item (kind code) with
     * what it covers and its reference for the teacher.
     */
    private Map<String, Object> attestationItem(long user, Language lang, String group, Instant now, Set<Long> exclude) {
        var options = shuffled(attestationOptions(lang, group, now, exclude));
        if (options.isEmpty()) throw noAttestationTask(lang, group, now, !exclude.isEmpty());
        var seen = attestationTasks("user_id=?", user);
        var running = attestationTasks("status='STARTED' and language=?", lang.name());
        var used = attestationTasks("group_name is ? and language=?", group, lang.name());
        options.sort(Comparator.comparing((Option o) -> seen.containsKey(o.id())).thenComparing(o -> running.containsKey(o.id()))
                             .thenComparing(Comparator.comparingInt(Option::covers).reversed()).thenComparingInt(o -> used.getOrDefault(o.id(), 0)));
        var o = options.getFirst();
        var plan = attestationPlan(group, lang, now);
        return obj("kind", "code", "language", lang.name(), "taskId", o.id(), "externalKey", o.key(), "skillCode", o.skill(), "skillTitle", titleOf(o.skill()), "difficulty", null,
                   "title", o.title(), "statement", o.statement(), "starterCode", o.starter(),
                   "attestation", true, "covers", o.covers(), "coversTitle", titleOf(o.skill()), "planTopics", plan == null ? null : plan.topics().size(), "reference", o.reference());
    }

    /**
     * Task id → how many attestations matching the condition held it (replaced tasks included).
     */
    private Map<Long, Integer> attestationTasks(String where, Object... params) {
        var counts = new HashMap<Long, Integer>();
        for (String items : db.queryForList("select items_json from board_tests where format='" + FORMAT_ATTESTATION + "' and items_json is not null and " + where, String.class, params))
            for (var item : read(items, new TypeReference<List<Map<String, Object>>>() {
            })) {
                var ids = new ArrayList<Object>();
                ids.add(item.get("taskId"));
                if (item.get("replacedTaskIds") instanceof List<?> earlier) ids.addAll(earlier);
                for (Object id : ids) if (id instanceof Number n) counts.merge(n.longValue(), 1, Integer::sum);
            }
        return counts;
    }

    /**
     * Lessons, the assistant and the console are closed while the student's attestation runs (owner, 2026-10-27).
     */
    void requireNoAttestation(long user) {
        if (count("select count(*) from board_tests where user_id=? and format=? and status='STARTED' and (paused_at is not null or ends_at>=?)", user, FORMAT_ATTESTATION, iso(now().minus(GRACE))) > 0)
            throw new ApiError("ATTESTATION_RUNNING", "Идёт аттестация — уроки и помощник откроются, когда сдашь работу");
    }

    /**
     * What the student's code shows of the topics an attestation covers (teacher only): per language construct taught
     * within the covered topics (CourseConstructs: if, switch, loops, arrays, methods, …) whether the reference uses it and
     * whether the student's code does (null without an answer). Lexical, a hint for the teacher — the checks decide.
     */
    private List<Map<String, Object>> coverage(Map<String, Object> t) {
        var item = items(t).stream().filter(i -> Boolean.TRUE.equals(i.get("attestation"))).findFirst().orElse(null);
        if (item == null || !(item.get("covers") instanceof Number covers)) return null;
        Language lang = Language.of(t.get("language"));
        var course = db.queryForList("select code from skills where language=? order by block_no,sort_order,code", String.class, lang.name());
        var expected = CourseConstructs.used(lang, (String) item.get("reference"));
        String answer = answers(t).get("code") instanceof String code && !code.isBlank() && !code.equals(item.get("starterCode")) ? code : null;
        var used = answer == null ? null : CourseConstructs.used(lang, answer);
        var rows = new ArrayList<Map<String, Object>>();
        for (var c : CourseConstructs.Construct.values()) {
            String topic = c.topic(lang);
            int at = topic == null ? -1 : course.indexOf(topic);
            if (at < 0 || at >= covers.intValue()) continue;
            rows.add(obj("construct", c.name(), "title", c.title, "topicTitle", titleOf(topic), "expected", expected.contains(c), "used", used == null ? null : used.contains(c)));
        }
        return rows;
    }

    private List<Map<String, Object>> itemsOf(Language lang, List<String> kinds, Map<String, Fit> chosen) {
        Map<String, String> titles = new HashMap<>();
        db.query("select code,title from skills where language=?", (RowCallbackHandler) rs -> titles.put(rs.getString(1), rs.getString(2)), lang.name());
        var items = new ArrayList<Map<String, Object>>();
        for (String kind : kinds) {
            var fit = chosen.get(kind);
            var c = fit.task();
            var item = obj("kind", kind, "language", lang.name(), "taskId", c.id(), "externalKey", c.key(), "skillCode", c.skill(), "skillTitle", titles.get(c.skill()),
                           "difficulty", c.difficulty(), "title", c.title(), "statement", c.statement());
            switch (kind) {
                case "parsons" -> parsonsItem(item, (BoardItems.Parsons) fit.detail(), c.reference());
                case "fix" -> {
                    var bug = (BoardItems.Bug) fit.detail();
                    item.put("program", bug.program());
                    item.put("bugDescription", bug.description());
                    item.put("reference", c.reference());
                }
                default -> item.put("starterCode", c.starter());
            }
            items.add(item);
        }
        return items;
    }

    // ---------------------------------------------------------------- teacher

    /**
     * The first topic with a bank (curated) candidate of the kind, else the first topic with any candidate (a generated
     * task); within a topic: an unsolved story, the kind's difficulty order, the kind's own preference, then random.
     */
    private Fit pick(Language lang, String kind, Collection<String> topics, Map<String, List<Candidate>> byTopic, Set<Long> solvedTasks, Set<String> solvedStories,
                     Set<Long> usedTasks, Set<String> usedStories) {
        var difficulties = BoardItems.kind(kind).difficulties();
        Set<Long> rejectedFixes = new HashSet<>();
        for (boolean bankOnly : new boolean[]{true, false})
            for (String topic : topics) {
                var fits = new ArrayList<Fit>();
                for (var c : shuffled(byTopic.getOrDefault(topic, List.of()))) {
                    if (usedTasks.contains(c.id()) || usedStories.contains(c.storyOrTask()) || bankOnly != c.curated() || rejectedFixes.contains(c.id()))
                        continue;
                    var fit = fit(lang, kind, c);
                    if (fit != null) fits.add(fit);
                }
                fits.sort(Comparator.comparing((Fit f) -> !f.task().curated()).thenComparing(f -> solved(f.task(), solvedTasks, solvedStories))
                                  .thenComparingInt(f -> f.task().difficulty() == null || !difficulties.contains(f.task().difficulty()) ? difficulties.size() : difficulties.indexOf(f.task().difficulty()))
                                  .thenComparingInt(Fit::rank));
                for (var candidate : fits) {
                    var f = "fix".equals(kind) ? visibleBug(lang, candidate) : candidate;
                    if (f == null) {
                        rejectedFixes.add(candidate.task().id());
                        continue;
                    }
                    usedTasks.add(f.task().id());
                    usedStories.add(f.task().storyOrTask());
                    return f;
                }
            }
        throw new ApiError("NO_BOARD_TASK", "Для задания «" + BoardItems.kind(kind).title() + "» не нашлось подходящей задачи. Выбери другую тему или формат");
    }

    /** A fix starts with a successful console run that differs from the output stated in the task. */
    private Fit visibleBug(Language lang, Fit fit) {
        var c = fit.task();
        TaskGoal goal = TaskGoal.fromJson(json, c.goalJson());
        String expected = goal != null && (goal.kind() == TaskGoal.Kind.OUTPUT_TEXT || goal.kind() == TaskGoal.Kind.FIXED_ARITHMETIC)
                ? goal.expectedOutput() : null;
        if (expected == null) {
            var reference = runner.console(lang, c.reference(), "");
            if ("UNAVAILABLE".equals(reference.status())) throw boardRunnerUnavailable();
            if (!"OK".equals(reference.status()) || reference.truncated() || reference.stdout() == null || reference.stdout().isBlank()) return null;
            expected = reference.stdout();
        }
        @SuppressWarnings("unchecked")
        var bugs = (List<BoardItems.Bug>) fit.detail();
        for (var bug : bugs) {
            var console = runner.console(lang, bug.program(), "");
            if ("UNAVAILABLE".equals(console.status())) throw boardRunnerUnavailable();
            if ("OK".equals(console.status()) && !console.truncated() &&
                !Objects.equals(console.stdout() == null ? "" : console.stdout(), expected))
                return new Fit(c, bug, bug.changed());
        }
        return null;
    }

    private static ApiError boardRunnerUnavailable() {
        return new ApiError("BOARD_RUNNER_UNAVAILABLE", "Не удалось подобрать задание: запуск кода сейчас недоступен. Попробуй ещё раз.");
    }

    /**
     * Whether a task fits a kind: parsons — the starter/reference shape (a distractor preferred), fix — a small bug among the wrong solutions, code — any (neither trivial nor long preferred).
     */
    private Fit fit(Language lang, String kind, Candidate c) {
        switch (kind) {
            case "parsons" -> {
                var p = BoardItems.parsons(lang, c.starter(), c.reference(), wrong(c));
                return p == null ? null : new Fit(c, p, p.extra() == null ? 1 : 0);
            }
            case "fix" -> {
                var bugs = BoardItems.bugs(lang, c.reference(), wrong(c));
                return bugs.isEmpty() ? null : new Fit(c, bugs, bugs.getFirst().changed());
            }
            // A task of a few lines is too easy for the board, a long one does not fit in its minutes; unknown size (a generated task) in between.
            default -> {
                Integer added = BoardItems.added(lang, c.starter(), c.reference());
                return new Fit(c, added, added == null ? 1 : added < BoardItems.TRIVIAL_CODE_LINES ? 2 : added <= BoardItems.SHORT_CODE_LINES ? 0 : 1);
            }
        }
    }

    private List<BoardItems.Wrong> wrong(Candidate c) {
        if (c.wrongJson() == null || c.wrongJson().isBlank()) return List.of();
        try {
            var list = new ArrayList<BoardItems.Wrong>();
            for (var w : json.readTree(c.wrongJson()))
                if (w.path("source").isTextual())
                    list.add(new BoardItems.Wrong(w.path("description").asText(""), w.path("source").asText()));
            return list;
        } catch (Exception e) {
            log.warn("Task {}: wrong_json is not readable: {}", c.id(), e.toString());
            return List.of();
        }
    }

    /**
     * The lines of a parsons item shuffled once (never in the solution order when another order exists), then numbered
     * l1…lN in the order shown; solution — the ids in the reference order; extraLineId — the extra line or null.
     */
    private void parsonsItem(Map<String, Object> item, BoardItems.Parsons p, String reference) {
        var pool = new ArrayList<String>(p.block());
        if (p.extra() != null) pool.add(p.extra());
        var order = new ArrayList<Integer>();
        for (int i = 0; i < pool.size(); i++) order.add(i);
        boolean another = new HashSet<>(p.block()).size() > 1;
        for (int attempt = 0; attempt < 100; attempt++) {
            Collections.shuffle(order, random);
            if (!another || !order.stream().filter(i -> i < p.block().size()).map(p.block()::get).toList().equals(p.block()))
                break;
        }
        var lines = new ArrayList<Map<String, Object>>();
        var ids = new String[pool.size()];
        for (int shown = 0; shown < order.size(); shown++) {
            ids[order.get(shown)] = "l" + (shown + 1);
            lines.add(obj("id", "l" + (shown + 1), "text", pool.get(order.get(shown))));
        }
        item.put("before", p.before());
        item.put("after", p.after());
        item.put("lines", lines);
        item.put("extraLines", p.extra() == null ? 0 : 1);
        item.put("solution", Arrays.asList(ids).subList(0, p.block().size()));
        item.put("extraLineId", p.extra() == null ? null : ids[pool.size() - 1]);
        item.put("reference", reference);
    }

    private <T> List<T> shuffled(List<T> list) {
        var copy = new ArrayList<>(list);
        Collections.shuffle(copy, random);
        return copy;
    }

    /**
     * The session status at the start of the test (ProgressAnalytics), null when the student is not a member of the course.
     */
    private String paceStatus(long user, Language lang, Instant now) {
        var session = analytics.studentSession(user, lang, now);
        return session == null ? null : (String) session.get("status");
    }

    /**
     * The checks of a finished test: every item's program like a lesson attempt (not credited); the grade by the checks; then the LLM.
     */
    void check(long id) {
        if (!processing.add("check:" + id)) return;
        try {
            var t = load(id);
            if (!"FINISHED".equals(t.get("status")) || t.get("results_json") != null) return;
            Language lang = Language.of(t.get("language"));
            var answers = answers(t);
            var results = new ArrayList<Map<String, Object>>();
            for (var item : items(t)) {
                String kind = (String) item.get("kind");
                try {
                    var result = checkItem(lang, item, answers.get(itemKey(item)));
                    result.put("itemKey", itemKey(item));
                    results.add(result);
                } catch (RuntimeException e) {
                    log.error("Board test {}: the {} item could not be checked", id, kind, e);
                    var result = failedCheck(kind, "Проверка не удалась: " + e.getMessage());
                    result.put("itemKey", itemKey(item));
                    results.add(result);
                }
            }
            int rule = grade(results, null);
            db.update("update board_tests set results_json=?,rule_grade=?,suggested_grade=? where id=?", write(results), String.valueOf(rule),
                      attestation(t) && rule < 5 ? null : String.valueOf(suggested(items(t), results, null)), id);
            log.info("Board test {} checked: {}, rule grade {}", id, results.stream().map(r -> r.get("kind") + (Boolean.TRUE.equals(r.get("passed")) ? " passed" : " failed")).toList(), rule);
            startAssessment(id);
        } catch (RuntimeException e) {
            // Stored as a failed check, so that the test is not checked again and again; the teacher grades it alone.
            log.error("Board test {} could not be checked", id, e);
            String error = "Проверка не удалась: " + e.getMessage();
            var results = new ArrayList<Map<String, Object>>();
            try {
                for (var item : items(load(id))) {
                    var result = failedCheck((String) item.get("kind"), error);
                    result.put("itemKey", itemKey(item));
                    results.add(result);
                }
            } catch (RuntimeException ignored) {
            }
            db.update("update board_tests set results_json=?,rule_grade='2',suggested_grade=case when format='ATTESTATION' then null else '2' end,assessment_json=? where id=? and results_json is null", write(results), write(unavailable(error)), id);
        } finally {
            processing.remove("check:" + id);
        }
    }

    /**
     * One item: parsons — the program assembled from before + the placed lines + after; fix and code — the student's final code.
     */
    private Map<String, Object> checkItem(Language lang, Map<String, Object> item, Object answer) {
        String kind = (String) item.get("kind");
        if (!"parsons".equals(kind)) return checkProgram(lang, kind, item, answer instanceof String code ? code : null);
        var texts = new HashMap<Object, String>();
        for (var line : lineList(item)) texts.put(line.get("id"), (String) line.get("text"));
        var placed = answer instanceof List<?> ids ? ids.stream().filter(texts::containsKey).map(texts::get).toList() : List.<String>of();
        if (placed.isEmpty()) {
            var result = obj("kind", kind, "passed", false, "output", "Программа не собрана", "outcome", null, "console", null, "unavailable", false);
            result.put("program", null);
            return result;
        }
        String program = BoardItems.assemble((String) item.get("before"), placed, (String) item.get("after"));
        var result = checkProgram(lang, kind, item, program);
        result.put("program", program);
        return result;
    }

    private Map<String, Object> checkProgram(Language lang, String kind, Map<String, Object> item, String code) {
        var result = obj("kind", kind, "passed", false, "output", null, "outcome", null, "console", null, "unavailable", false);
        if (code == null || code.isBlank()) {
            result.put("output", "Код не написан");
            return result;
        }
        var rows = db.queryForList("select test_source,goal_json from tasks where id=?", ((Number) item.get("taskId")).longValue());
        if (rows.isEmpty()) {
            result.put("output", "Задача удалена из банка");
            return result;
        }
        if (!runner.status(lang).available()) {
            result.put("output", "Проверка " + lang.title + " была недоступна");
            result.put("unavailable", true);
            return result;
        }
        // The console run goes alongside the check, as for a lesson attempt.
        var console = CompletableFuture.supplyAsync(() -> {
            try {
                return runner.console(lang, code);
            } catch (RuntimeException e) {
                log.warn("Board console run failed: {}", e.toString());
                return null;
            }
        }, executor);
        TaskGoal goal = TaskGoal.fromJson(json, (String) rows.getFirst().get("goal_json"));
        var cases = db.query("select ordinal,input,expected,is_public from task_cases where task_id=? order by ordinal",
                             (rs, i) -> new TestCases.Case(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getInt(4) == 1), item.get("taskId"));
        // «Calculate» tasks: the syntax tree decides whether the answer was calculated (a lesson asks the LLM first; here the LLM assesses the whole test).
        var run = !cases.isEmpty() ? verifier.runCases(lang, code, goal, TestCases.sample(cases, random)) : verifier.run(lang, code, (String) rows.getFirst().get("test_source"), goal);
        var printed = console.join();
        result.put("passed", run.passed());
        result.put("output", run.output());
        result.put("outcome", run.outcome().name());
        result.put("console", printed == null ? null : printed.view());
        result.put("unavailable", run.outcome() == PistonCodeRunner.Outcome.UNAVAILABLE);
        return result;
    }

    /**
     * The LLM's verdicts in the background; UNAVAILABLE at once when the LLM is off.
     */
    private void startAssessment(long id) {
        boolean available = generator.available();
        var state = available ? Map.of("status", "PENDING") : unavailable("LLM выключена или недоступна");
        db.update("update board_tests set assessment_json=?, suggested_grade=case when format='ATTESTATION' and rule_grade='2' then null else suggested_grade end where id=?",
                  write(state), id);
        if (!available) return;
        executor.execute(() -> assess(id));
    }

    /**
     * Attestations use a 100-point rubric. Ordinary board tests keep weighted verdicts.
     */
    void assess(long id) {
        if (!processing.add("assess:" + id)) return;
        try {
            var t = load(id);
            if (!(t.get("assessment") instanceof Map<?, ?> a) || !"PENDING".equals(a.get("status")) || t.get("results_json") == null)
                return;
            var items = items(t);
            var results = results(t);
            var request = assessmentRequest(t, null);
            long user = ((Number) t.get("user_id")).longValue();
            Map<String, Object> assessment;
            try {
                var review = generator.assessBoardTest(user, request);
                assessment = attestation(t) ? attestationReview(review, results.getFirst()) : review.view();
            } catch (LlmUnavailableException e) {
                log.warn("Board test {} not assessed: {}", id, e.getMessage());
                assessment = unavailable(e.getMessage());
            }
            String suggestedGrade = suggestedWithAccepted(t, items, results, assessment);
            int grade = grade(counted(t, results), countedAssessment(t, assessment));
            log.info("Board test {} assessed: {}, grade with the verdicts {}, suggested {}", id, assessment.get("status"), grade, suggestedGrade);
            db.update("update board_tests set assessment_json=?,suggested_grade=? where id=?", write(assessment), suggestedGrade, id);
        } catch (RuntimeException e) {
            log.error("Board test {} could not be assessed", id, e);
            db.update("update board_tests set assessment_json=? where id=? and json_extract(assessment_json,'$.status')='PENDING'", write(unavailable("Ошибка оценки: " + e.getMessage())), id);
        } finally {
            processing.remove("assess:" + id);
        }
    }

    private BoardAssessmentRequest assessmentRequest(Map<String, Object> t, String wish) {
        var items = items(t);
        var answers = answers(t);
        var results = results(t);
        var runs = runs(t);
        var recentRuns = new ArrayList<BoardAssessmentRequest.Run>();
        for (var run : runs.subList(Math.max(0, runs.size() - LLM_RUNS), runs.size())) {
            var console = run.get("console") instanceof Map<?, ?> c ? c : Map.of();
            recentRuns.add(new BoardAssessmentRequest.Run(run.get("item") == null ? "code" : (String) run.get("item"), (String) run.get("code"), String.valueOf(console.get("status")), (String) console.get("stdout"), (String) console.get("error")));
        }
        var requestItems = new ArrayList<BoardAssessmentRequest.Item>();
        for (var item : items) {
            String kind = (String) item.get("kind");
            if (!BoardItems.ALL.contains(kind)) continue;
            String key = itemKey(item);
            var result = results.stream().filter(r -> key.equals(itemKey(r))).findFirst().orElse(Map.of());
            boolean passed = Boolean.TRUE.equals(result.get("passed"));
            String output = (String) result.get("output");
            int weight = attestation(t) ? 100 : BoardItems.kind(kind).weight();
            if (attestation(t) && result.get("console") instanceof Map<?, ?> console)
                output = output + "\nКонсоль итогового решения: " + write(console);
            requestItems.add(switch (kind) {
                case "parsons" -> {
                    var texts = new HashMap<Object, String>();
                    for (var line : lineList(item)) texts.put(line.get("id"), (String) line.get("text"));
                    var solution = item.get("solution") instanceof List<?> ids ? ids.stream().map(texts::get).toList() : List.<String>of();
                    yield new BoardAssessmentRequest.Item(kind, (String) item.get("title"), (String) item.get("statement"), weight, solution, texts.get(item.get("extraLineId")), null, null,
                                                          (String) result.get("program"), passed, output, key);
                }
                case "fix" ->
                        new BoardAssessmentRequest.Item(kind, (String) item.get("title"), (String) item.get("statement"), weight, null, null, (String) item.get("program"), (String) item.get("bugDescription"),
                                                        answers.get(key) instanceof String s ? s : null, passed, output, key);
                default ->
                        new BoardAssessmentRequest.Item(kind, (String) item.get("title"), (String) item.get("statement"), weight, null, null, null, null,
                                                        answers.get(key) instanceof String s ? s : null, passed, output, key);
            });
        }
        String skill = (String) items.stream().filter(i -> "code".equals(i.get("kind"))).findFirst().orElse(items.getFirst()).get("skillCode");
        return new BoardAssessmentRequest(Language.of(t.get("language")), skill, requestItems, recentRuns, Integer.parseInt((String) t.get("rule_grade")), wish, attestation(t) ? duration(t) : 0);
    }

    String commentDraft(long id, String wish) {
        if (wish == null || wish.isBlank() || wish.length() > COMMENT_MAX)
            throw new ApiError("INVALID_COMMENT_WISH", "Введи пожелание длиной до " + COMMENT_MAX + " символов");
        var test = load(id);
        if (!"FINISHED".equals(test.get("status")) || test.get("results_json") == null || test.get("rule_grade") == null)
            throw new ApiError("BOARD_TEST_NOT_CHECKED", "Сначала дождись результатов проверки");
        if (!generator.available()) throw new ApiError("LLM_UNAVAILABLE", "Помощник сейчас недоступен");
        try {
            var request = assessmentRequest(test, wish.strip());
            long user = ((Number) test.get("user_id")).longValue();
            String draft = generator.assessBoardTest(user, request).studentComment();
            if (draft == null || draft.isBlank()) throw new ApiError("EMPTY_COMMENT", "Помощник вернул пустой комментарий");
            return draft.strip();
        } catch (LlmUnavailableException e) {
            throw new ApiError("LLM_UNAVAILABLE", "Не удалось подготовить черновик комментария");
        }
    }

    /**
     * GET /api/admin/board: the group's students with presence and history, whom to call, the active calls and tests.
     */
    Map<String, Object> overview(String group, String language) {
        Instant now = now();
        settle(now);
        String name = existingGroup(group);
        Language lang = course(name, language);
        var members = db.queryForList("select id,login,display_name,session_participant from users where role='STUDENT' and group_name=?", name);
        var ids = members.stream().map(m -> ((Number) m.get("id")).longValue()).toList();
        String in = in(ids.size());
        long since = now.minus(Duration.ofMinutes(PRESENT_MINUTES)).getEpochSecond();
        Set<Long> present = new HashSet<>(db.queryForList("select distinct user_id from lessons where language=? and user_id in " + in + " and (finished_at is null or "
                                                                  + epoch("last_activity_at") + ">=? or " + epoch("started_at") + ">=?)", Long.class, concat(new Object[]{lang.name()}, ids.toArray(), new Object[]{since, since})));
        Map<Long, Object[]> history = new HashMap<>();
        db.query("select user_id,max(case when status in ('STARTED','FINISHED') then started_at end),coalesce(sum(status='FINISHED'),0) from board_tests where language=? and format='TEST' and user_id in " + in + " group by user_id",
                 (RowCallbackHandler) rs -> history.put(rs.getLong(1), new Object[]{rs.getString(2), rs.getInt(3), null}), concat(new Object[]{lang.name()}, ids.toArray()));
        db.query("select b.user_id,b.final_grade from board_tests b where b.language=? and b.user_id in " + in + " and b.id=(select x.id from board_tests x where x.user_id=b.user_id and x.language=b.language and x.format='TEST' and x.final_grade is not null order by coalesce(x.started_at,x.called_at) desc,x.id desc limit 1)",
                 (RowCallbackHandler) rs -> history.computeIfAbsent(rs.getLong(1), k -> new Object[]{null, 0, null})[2] = rs.getString(2), concat(new Object[]{lang.name()}, ids.toArray()));
        // The latest attestation of each member that was not cancelled or expired.
        Map<Long, Map<String, Object>> attested = new HashMap<>();
        db.query("select b.user_id,b.id,b.status,b.final_grade,coalesce(b.started_at,b.called_at) from board_tests b where b.language=? and b.user_id in " + in + " and b.id=(select x.id from board_tests x where x.user_id=b.user_id and x.language=b.language and x.format='ATTESTATION' and x.status not in ('CANCELLED','EXPIRED') order by coalesce(x.started_at,x.called_at) desc,x.id desc limit 1)",
                 (RowCallbackHandler) rs -> attested.put(rs.getLong(1), obj("testId", rs.getLong(2), "status", rs.getString(3), "grade", rs.getString(4), "at", rs.getString(5))), concat(new Object[]{lang.name()}, ids.toArray()));
        Set<Long> busy = new HashSet<>(db.queryForList("select user_id from board_tests where status in ('CALLED','STARTED') and user_id in " + in, Long.class, ids.toArray()));
        var collator = collator();
        var standings = analytics.standings(name, lang, now);
        var view = new ArrayList<Map<String, Object>>();
        for (var m : members.stream().sorted(Comparator.comparing((Map<String, Object> m) -> m.get("display_name") == null ? "" : (String) m.get("display_name"), collator).thenComparing(m -> (String) m.get("login"))).toList()) {
            long user = ((Number) m.get("id")).longValue();
            var h = history.getOrDefault(user, new Object[]{null, 0, null});
            var standing = standings.get(user);
            view.add(obj("userId", user, "login", m.get("login"), "displayName", m.get("display_name"), "present", present.contains(user), "lastTestAt", h[0], "tests", h[1], "lastGrade", h[2],
                         "lag", standing == null ? null : standing.lag(), "status", standing == null ? null : standing.status(), "farthest", standing == null ? null : standing.farthest(),
                         "attestation", attested.get(user)));
        }
        // Whom to call: members taking the session and not called right now; present ones first; never tested, then the
        // longest ago; one of the three oldest at random — stable until a test is called, so the polling page does not flicker.
        var pool = members.stream().filter(m -> ((Number) m.get("session_participant")).intValue() == 1).map(m -> ((Number) m.get("id")).longValue()).filter(u -> !busy.contains(u)).toList();
        if (pool.stream().anyMatch(present::contains)) pool = pool.stream().filter(present::contains).toList();
        // Never tested come first: while there are any, the pick is among them only (a student who has just answered is not
        // suggested again because he is «one of the three oldest» of a small class).
        var never = pool.stream().filter(u -> history.getOrDefault(u, new Object[]{null, 0, null})[0] == null).sorted().toList();
        var oldest = !never.isEmpty() ? never
                : pool.stream().sorted(Comparator.comparing((Long u) -> (String) history.getOrDefault(u, new Object[]{null, 0, null})[0], Comparator.nullsFirst(Comparator.naturalOrder())).thenComparing(u -> u)).limit(3).toList();
        long seed = Objects.hash(name, lang.name(), db.queryForObject("select coalesce(max(id),0) from board_tests", Long.class), ProgressAnalytics.day(now));
        Long suggestion = oldest.isEmpty() ? null : oldest.get(new SplittableRandom(seed).nextInt(oldest.size()));
        var active = db.queryForList("select id from board_tests where group_name=? and language=? and (status in ('CALLED','STARTED') or called_at>=? or (status='FINISHED' and final_grade is null)) order by called_at desc,id desc",
                                     Long.class, name, lang.name(), iso(now.minus(ACTIVE_RECENT))).stream().map(id -> summary(load(id))).toList();
        var plan = pacePlan(name, lang, now);
        var pace = plan == null ? null : obj("topics", plan.topics().size(), "total", plan.total(), "lastTopic", plan.topics().isEmpty() ? null : titleOf(plan.topics().getLast()),
                                             "start", plan.start().toString(), "session", plan.session().toString());
        int attestationPool = count("select count(*) from tasks where language=? and active=1 and mode=?", lang.name(), AttestationBank.ATTESTATION.mode());
        var aPlan = attestationPlan(name, lang, now);
        var variant = attestationVariant();
        var attestation = obj("tasks", attestationOptions(lang, name, now, Set.of()).size(), "total", attestationPool, "minutes", ATTESTATION_MINUTES,
                              "variant", variant == null ? null : variant.id(), "variantTitle", variant == null ? null : variant.title(),
                              "planDate", variant == null || variant.day() == null ? null : variant.day().toString(), "planTopics", aPlan == null ? null : aPlan.topics().size(),
                              "planLastTopic", aPlan == null || aPlan.topics().isEmpty() ? null : titleOf(aPlan.topics().getLast()));
        return obj("group", name, "language", lang.name(), "members", view, "suggested", suggestion, "active", active, "pace", pace, "settings", settings(), "attestation", attestation);
    }

    /**
     * POST /api/admin/board/call: a new call — a test with the kinds chosen (all three when absent) or an attestation
     * (format ATTESTATION, minutes: any positive number, ATTESTATION_MINUTES when absent); the student's earlier calls that
     * were not started are cancelled.
     */
    Map<String, Object> call(long admin, Map<String, Object> body) {
        if (body == null || !(body.get("userId") instanceof Number user))
            throw new ApiError("INVALID_STUDENT", "Нужен userId студента");
        if (body.get("language") != null && !(body.get("language") instanceof String))
            throw new ApiError("UNKNOWN_LANGUAGE", "Неизвестный язык курса");
        Object format = body.get("format") == null ? FORMAT_TEST : body.get("format");
        if (!FORMAT_TEST.equals(format) && !FORMAT_ATTESTATION.equals(format))
            throw new ApiError("INVALID_FORMAT", "format — TEST или ATTESTATION");
        Language lang = Language.parse((String) body.get("language"));
        if (FORMAT_ATTESTATION.equals(format) && body.get("taskId") != null) throw new ApiError("INVALID_FORMAT", "Задача из банка доступна только для обычного вызова");
        if (FORMAT_ATTESTATION.equals(format))
            return summary(load(call(admin, user.longValue(), lang, List.of("code"), seconds(body.get("minutes")), FORMAT_ATTESTATION)));
        if (body.get("taskId") != null) {
            if (!(body.get("taskId") instanceof Number task) || task.longValue() <= 0 || task.doubleValue() != task.longValue())
                throw new ApiError("INVALID_TASK", "Некорректный ID задачи");
            BoardTaskBank.item(db, lang, task.longValue());
            return summary(load(call(admin, user.longValue(), lang, List.of("code"), BoardItems.seconds(List.of("code")), FORMAT_TEST, write(obj("taskId", task.longValue())))));
        }
        var kinds = BoardItems.parse(body.get("kinds"));
        var rows = db.queryForList("select group_name from users where id=? and role='STUDENT'", user.longValue());
        if (rows.isEmpty()) throw new NotFoundError("STUDENT_NOT_FOUND", "Студент не найден");
        var selection = validateSelection(body, lang, (String) rows.getFirst().get("group_name"));
        long id = call(admin, user.longValue(), lang, kinds, BoardItems.seconds(kinds), FORMAT_TEST, selection == null ? null : write(selection));
        return summary(load(id));
    }

    /**
     * The topics always come from the range of chooseItems (source RANGE); an older client's «source» is ignored. An
     * attestation is refused at once when the pool has no task for the group's plan.
     */
    private long call(long admin, long user, Language lang, List<String> kinds, int seconds, String format) {
        return call(admin, user, lang, kinds, seconds, format, null);
    }

    private long call(long admin, long user, Language lang, List<String> kinds, int seconds, String format, String selection) {
        var rows = db.queryForList("select group_name from users where id=? and role='STUDENT'", user);
        if (rows.isEmpty()) throw new NotFoundError("STUDENT_NOT_FOUND", "Студент не найден");
        Instant now = now();
        settle(now);
        String source = SOURCE_RANGE, group = (String) rows.getFirst().get("group_name");
        if (selection != null && FORMAT_TEST.equals(format)) {
            var temporary = new HashMap<String, Object>();
            temporary.put("selection_json", selection);
            var topics = selectedTopics(temporary);
            if (topics != null) chooseItems(user, lang, kinds, selectionMinimum(temporary, lang, now), now, new HashMap<>(), new HashSet<>(), new HashSet<>(), topics, true);
        }
        if (FORMAT_ATTESTATION.equals(format) && attestationOptions(lang, group, now, Set.of()).isEmpty())
            throw noAttestationTask(lang, group, now, false);
        db.update("update board_tests set status='CANCELLED' where user_id=? and status='CALLED'", user);
        long id = db.queryForObject("insert into board_tests(user_id,group_name,language,status,called_at,called_by,call_expires_at,kinds,duration_seconds,source,format,selection_json) values(?,?,?,'CALLED',?,?,?,?,?,?,?,?) returning id", Long.class,
                                    user, group, lang.name(), iso(now), admin, iso(now.plus(CALL)), write(kinds), seconds, source, format, selection);
        if (FORMAT_ATTESTATION.equals(format))
            log.info("Student {} called to an attestation ({}, {} s) by admin {}: test {}", user, lang, seconds, admin, id);
        else
            log.info("Student {} called to the board ({}, {}, {}) by admin {}: test {}", user, lang, kinds, source, admin, id);
        return id;
    }

    /**
     * POST /api/admin/board/tests/{id}/recall: a new call for the same student, course, format, kinds and time.
     */
    Map<String, Object> recall(long admin, long id) {
        var t = load(id);
        long newId = call(admin, ((Number) t.get("user_id")).longValue(), Language.of(t.get("language")), kinds(t), duration(t), format(t), (String) t.get("selection_json"));
        return adminView(load(newId));
    }

    /**
     * PATCH /api/admin/board/tests/{id}/call {kinds?} (an attestation: {minutes?}): another set of kinds of a call not
     * started yet (CALLED or EXPIRED); the time of the test follows the kinds (an attestation: the minutes), the expiry stays
     * (the teacher has «Продлить»); an older call gets the range rule.
     */
    Map<String, Object> editCall(long id, Map<String, Object> body) {
        Instant now = now();
        settle(now);
        var t = load(id);
        requireEditable(t);
        if (selection(t) != null && selection(t).containsKey("taskId")) throw new ApiError("BOARD_FIXED_TASK", "Выбранную задачу нельзя изменить");
        if (attestation(t)) {
            int seconds = body != null && body.get("minutes") != null ? seconds(body.get("minutes")) : duration(t);
            if (db.update("update board_tests set duration_seconds=? where id=? and status in ('CALLED','EXPIRED')", seconds, id) == 0)
                requireEditable(load(id));
            log.info("Board test {} attestation call edited: {} s → {} s", id, duration(t), seconds);
            return adminView(load(id));
        }
        var kinds = body != null && body.get("kinds") != null ? BoardItems.parse(body.get("kinds")) : kinds(t);
        if (selectedTopics(t) != null) {
            Language lang = Language.of(t.get("language"));
            chooseItems(((Number) t.get("user_id")).longValue(), lang, kinds, selectionMinimum(t, lang, now), now, new HashMap<>(), new HashSet<>(), new HashSet<>(), selectedTopics(t), true);
        }
        if (db.update("update board_tests set kinds=?,source=?,duration_seconds=? where id=? and status in ('CALLED','EXPIRED')", write(kinds), SOURCE_RANGE, BoardItems.seconds(kinds), id) == 0)
            requireEditable(load(id));
        log.info("Board test {} call edited: {} → {}", id, kinds(t), kinds);
        return adminView(load(id));
    }

    Map<String, Object> addItem(long id, Map<String, Object> body) {
        Instant now = now();
        settle(now);
        String topic = body != null && body.get("topic") instanceof String value ? value : "";
        String kind = body != null && body.get("kind") instanceof String value ? value : "";
        if (!BoardItems.ALL.contains(kind)) throw new ApiError("INVALID_ITEM", "Неизвестный формат задания");
        for (int attempt = 0; ; attempt++) {
            var t = load(id);
            if (!"STARTED".equals(t.get("status")) || !(t.get("paused_at") == null ? now() : instant(t.get("paused_at"))).isBefore(instant(t.get("ends_at"))))
                throw new ApiError("BOARD_TEST_NOT_RUNNING", "Добавить задание можно только в идущий тест");
            if (attestation(t))
                throw new ApiError("BOARD_FIXED_TASK", "В этот тест нельзя добавить задание");
            Language lang = Language.of(t.get("language"));
            if (!topic.isBlank() && count("select count(*) from skills where language=? and code=?", lang.name(), topic) == 0)
                throw new ApiError("INVALID_TOPICS", "Неизвестная тема курса");
            var items = new ArrayList<>(allItems(t));
            Set<Long> usedTasks = new HashSet<>();
            for (var existing : items) {
                usedTasks.add(((Number) existing.get("taskId")).longValue());
                if (existing.get("replacedTaskIds") instanceof List<?> earlier)
                    for (Object e : earlier) usedTasks.add(((Number) e).longValue());
            }
            Set<String> usedStories = new HashSet<>();
            if (!usedTasks.isEmpty()) db.query("select id,source='CURATED',external_key from tasks where id in " + in(usedTasks.size()), (RowCallbackHandler) rs -> {
                String external = rs.getString(3);
                usedStories.add(rs.getInt(2) == 1 && external != null && external.matches("curated:[^:]+:.+") ? story(external) : "task:" + rs.getLong(1));
            }, usedTasks.toArray());
            var minimum = selectionMinimum(t, lang, now);
            var topics = topic.isBlank() ? selectedTopics(t) : List.of(topic);
            if (topics == null) {
                var call = selection(t);
                topics = call != null && call.get("date") != null ? minimum : items.stream()
                        .filter(item -> !item.containsKey("itemKey") && !removed(item))
                        .map(item -> (String) item.get("skillCode")).distinct().toList();
            }
            var fresh = chooseItems(((Number) t.get("user_id")).longValue(), lang, List.of(kind), minimum, now,
                    new HashMap<>(), usedTasks, usedStories, topics, false).getFirst();
            int suffix = 1;
            Set<String> keys = new HashSet<>();
            for (var existing : items) keys.add(itemKey(existing));
            while (keys.contains(kind + "_" + suffix)) suffix++;
            String key = kind + "_" + suffix;
            fresh.put("itemKey", key);
            fresh.put("addedTopic", fresh.get("skillCode"));
            items.add(fresh);
            var set = answersUpdate(Map.of(key, initialAnswer(fresh)));
            var params = new ArrayList<Object>();
            params.add(write(items));
            params.addAll(set.params());
            params.add(id);
            params.add(revision(t));
            params.add(iso(now()));
            if (db.update("update board_tests set items_json=?,answers_json=" + set.sql() + ",items_revision=items_revision+1 where id=? and status='STARTED' and items_revision=? and ends_at>coalesce(paused_at,?)", params.toArray()) > 0)
                return adminView(load(id));
            if (attempt > 0) throw new ApiError("BOARD_TEST_CHANGED", "Тест только что изменился — попробуй ещё раз");
        }
    }

    /**
     * POST /api/admin/board/tests/{id}/items/{kind}/replace: another task for one item of a running test — the same kind and
     * source rules (an attestation: another pool task by its rules), never a task or story the test holds or held (the item
     * keeps them in replacedTaskIds); the item's answer
     * starts over, the timer goes on, items_revision grows so that the test screen reloads the item.
     */
    Map<String, Object> replaceItem(long id, String key) {
        Instant now = now();
        settle(now);
        for (int attempt = 0; ; attempt++) {
            var t = load(id);
            if (!"STARTED".equals(t.get("status")) || (t.get("paused_at") == null && now.isAfter(instant(t.get("ends_at")).plus(GRACE))))
                throw new ApiError("BOARD_TEST_NOT_RUNNING", "Заменить задание можно только в идущем тесте");
            var items = new ArrayList<>(allItems(t));
            int index = -1;
            for (int i = 0; i < items.size(); i++) if (itemKey(items.get(i)).equals(key) && !removed(items.get(i))) index = i;
            if (index < 0)
                throw new ApiError("INVALID_ITEM", "В этом тесте нет такого задания");
            if (selection(t) != null && selection(t).containsKey("taskId") && !items.get(index).containsKey("itemKey"))
                throw new ApiError("BOARD_FIXED_TASK", "Выбранную задачу нельзя заменить");
            String kind = (String) items.get(index).get("kind");
            Language lang = Language.of(t.get("language"));
            long user = ((Number) t.get("user_id")).longValue();
            var minimum = selectionMinimum(t, lang, now);
            // Every task the test holds or held is excluded, with its story; the other items keep their topics for the order of topics.
            Set<Long> usedTasks = new HashSet<>();
            Map<String, Fit> chosen = new HashMap<>();
            for (var item : items) {
                long task = ((Number) item.get("taskId")).longValue();
                usedTasks.add(task);
                if (item.get("replacedTaskIds") instanceof List<?> earlier)
                    for (Object e : earlier) usedTasks.add(((Number) e).longValue());
                if (!key.equals(itemKey(item)) && !removed(item) && !kind.equals(item.get("kind")) && BoardItems.ALL.contains(item.get("kind")))
                    chosen.put((String) item.get("kind"), new Fit(new Candidate(task, (String) item.get("skillCode"), null, null, null, null, false, null, null, null, null, null), null, 0));
            }
            Set<String> usedStories = new HashSet<>();
            db.query("select id,source='CURATED',external_key from tasks where id in " + in(usedTasks.size()), (RowCallbackHandler) rs -> {
                String external = rs.getString(3);
                usedStories.add(rs.getInt(2) == 1 && external != null && external.matches("curated:[^:]+:.+") ? story(external) : "task:" + rs.getLong(1));
            }, usedTasks.toArray());
            var old = items.get(index);
            var fresh = attestation(t) ? attestationItem(user, lang, (String) t.get("group_name"), now, usedTasks)
                    : chooseItems(user, lang, List.of(kind), minimum, now, chosen, usedTasks, usedStories,
                            old.get("addedTopic") instanceof String topic ? List.of(topic) : selectedTopics(t), selection(t) != null).getFirst();
            var replaced = new ArrayList<Object>(old.get("replacedTaskIds") instanceof List<?> earlier ? earlier : List.of());
            replaced.add(old.get("taskId"));
            if (old.containsKey("itemKey")) fresh.put("itemKey", key);
            if (old.containsKey("addedTopic")) fresh.put("addedTopic", old.get("addedTopic"));
            fresh.put("replacedTaskIds", replaced);
            fresh.put("replacedRevision", revision(t) + 1);
            items.set(index, fresh);
            var set = answersUpdate(Map.of(key, initialAnswer(fresh)));
            var params = new ArrayList<Object>();
            params.add(write(items));
            params.addAll(set.params());
            // An attestation's new task: a new checkpoint from now (AttestationCheckpoint), its time counted like the end's.
            Instant base = t.get("paused_at") == null ? now : instant(t.get("paused_at"));
            Instant deadline = attestation(t) ? checkpoint.deadline(fresh.get("taskId"), base, instant(t.get("ends_at"))) : null;
            params.add(attestation(t) ? 1 : 0);
            params.add(deadline == null ? null : iso(deadline));
            params.add(attestation(t) ? 1 : 0);
            params.add(id);
            params.add(revision(t));
            if (db.update("update board_tests set items_json=?,answers_json=" + set.sql() + ",items_revision=items_revision+1,"
                                  + "checkpoint_at=case when ? then ? else checkpoint_at end,checkpoint_status=case when ? then null else checkpoint_status end where id=? and status='STARTED' and items_revision=?", params.toArray()) > 0) {
                log.info("Board test {}: the {} item replaced, task {} → {}", id, kind, old.get("taskId"), fresh.get("taskId"));
                return adminView(load(id));
            }
            if (attempt > 0) throw new ApiError("BOARD_TEST_CHANGED", "Тест только что изменился — попробуй ещё раз");
        }
    }

    /**
     * POST /api/admin/board/tests/{id}/items/{key}/remove: the teacher takes one item out of a running test (owner,
     * 2026-12-21). The item stays in items_json marked removedRevision — its task is not chosen again in this test, its key
     * is not reused, the answer typed so far stays in answers_json — but the screens, the checks, the assessment and the
     * points no longer see it. The last item and an attestation's task cannot be removed; the timer goes on.
     */
    Map<String, Object> removeItem(long id, String key) {
        Instant now = now();
        settle(now);
        for (int attempt = 0; ; attempt++) {
            var t = load(id);
            if (!"STARTED".equals(t.get("status")) || (t.get("paused_at") == null && now.isAfter(instant(t.get("ends_at")).plus(GRACE))))
                throw new ApiError("BOARD_TEST_NOT_RUNNING", "Убрать задание можно только в идущем тесте");
            if (attestation(t))
                throw new ApiError("BOARD_FIXED_TASK", "Из аттестации нельзя убрать задание");
            var items = new ArrayList<Map<String, Object>>(allItems(t));
            int index = -1;
            for (int i = 0; i < items.size(); i++) if (itemKey(items.get(i)).equals(key) && !removed(items.get(i))) index = i;
            if (index < 0)
                throw new ApiError("INVALID_ITEM", "В этом тесте нет такого задания");
            if (items.stream().filter(item -> !removed(item)).count() < 2)
                throw new ApiError("BOARD_LAST_ITEM", "Это последнее задание теста — его можно заменить, но не убрать");
            var item = new LinkedHashMap<>(items.get(index));
            item.put("removedRevision", revision(t) + 1);
            items.set(index, item);
            if (db.update("update board_tests set items_json=?,items_revision=items_revision+1 where id=? and status='STARTED' and items_revision=?", write(items), id, revision(t)) > 0) {
                log.info("Board test {}: the {} item removed (task {})", id, key, item.get("taskId"));
                return adminView(load(id));
            }
            if (attempt > 0) throw new ApiError("BOARD_TEST_CHANGED", "Тест только что изменился — попробуй ещё раз");
        }
    }

    /**
     * POST /api/admin/board/tests/{id}/cancel: a call or a running test; a finished test can only be deleted.
     */
    Map<String, Object> cancel(long id) {
        settle();
        var t = load(id);
        if ("STARTED".equals(t.get("status"))) rememberRemoved(t);
        if ("FINISHED".equals(t.get("status")))
            throw new ApiError("BOARD_TEST_FINISHED", "Тест уже сдан — его можно удалить");
        db.update("update board_tests set status='CANCELLED' where id=? and status<>'FINISHED'", id);
        log.info("Board test {} cancelled", id);
        return adminView(load(id));
    }

    /**
     * POST /api/admin/board/tests/{id}/release: the student's computer froze or lost its storage — the running test is no
     * longer tied to that browser; the next browser of the student continues it with the saved answers. Not for a station's test.
     */
    /** Released tests: id → the browser they were taken from; that browser may not claim the test again. */
    private final java.util.concurrent.ConcurrentHashMap<Long, String> releasedDevices = new java.util.concurrent.ConcurrentHashMap<>();

    /** After a release the first other browser of the student that opens or writes the test takes it over; the released one stays out. */
    private void claim(Map<String, Object> t, String device) {
        if (t.get("device") != null || t.get("station_id") != null || !"STARTED".equals(t.get("status"))) return;
        String hash = deviceHash(device);
        long id = ((Number) t.get("id")).longValue();
        String released = releasedDevices.get(id);
        if (hash == null || hash.equals(released)) { if (released != null) t.put("device", "released"); return; }
        if (db.update("update board_tests set device=? where id=? and device is null", hash, id) == 1) { t.put("device", hash); releasedDevices.remove(id); }
        else t.put("device", db.queryForObject("select device from board_tests where id=?", String.class, id));
    }

    Map<String, Object> releaseDevice(long id) {
        settle();
        var t = load(id);
        if (!"STARTED".equals(t.get("status"))) throw new ApiError("BOARD_TEST_NOT_RUNNING", "Тест сейчас не идёт");
        if (t.get("station_id") != null) throw new ApiError("BOARD_TEST_AT_STATION", "Тест идёт на компьютере у доски");
        if (t.get("device") != null) releasedDevices.put(id, (String) t.get("device"));
        db.update("update board_tests set device=null where id=? and status='STARTED'", id);
        log.info("Board test {}: device released", id);
        return adminView(load(id));
    }

    /**
     * POST /api/admin/board/tests/{id}/extend: more time for a call (an expired one comes back) or for a running test.
     */
    Map<String, Object> extend(long id, Map<String, Object> body) {
        Object value = body == null || body.get("seconds") == null ? 60 : body.get("seconds");
        if (!(value instanceof Integer seconds) || seconds < 1 || seconds > EXTEND_MAX_SECONDS)
            throw new ApiError("INVALID_SECONDS", "seconds — целое число от 1 до " + EXTEND_MAX_SECONDS);
        Instant now = now();
        settle(now);
        for (;;) {
            var t = load(id);
            int updated;
            switch ((String) t.get("status")) {
                case "CALLED", "EXPIRED" -> updated = db.update(
                        "update board_tests set status='CALLED',call_expires_at=? where id=? and status=? and call_expires_at is ?",
                        iso(later(instant(t.get("call_expires_at")), now).plusSeconds(seconds)), id, t.get("status"), t.get("call_expires_at"));
                case "STARTED" -> {
                    Instant base = t.get("paused_at") == null ? now : instant(t.get("paused_at"));
                    updated = db.update("update board_tests set ends_at=? where id=? and status='STARTED' and ends_at is ? and paused_at is ?",
                            iso(later(instant(t.get("ends_at")), base).plusSeconds(seconds)), id, t.get("ends_at"), t.get("paused_at"));
                }
                default -> throw new ApiError("BOARD_TEST_NOT_RUNNING", "Продлить можно только вызов или идущий тест");
            }
            if (updated > 0) break;
        }
        log.info("Board test {} extended by {} s", id, seconds);
        return adminView(load(id));
    }

    Map<String, Object> pause(long id, boolean pause) {
        Instant now = now();
        settle(now);
        for (;;) {
            var t = load(id);
            if (!"STARTED".equals(t.get("status"))) throw new ApiError("BOARD_TEST_NOT_RUNNING", "Тест не идёт");
            if (pause && t.get("paused_at") == null) {
                if (!now.isBefore(instant(t.get("ends_at")))) throw over();
                if (db.update("update board_tests set paused_at=? where id=? and status='STARTED' and paused_at is null and ends_at is ?",
                        iso(now), id, t.get("ends_at")) > 0) break;
            } else if (!pause && t.get("paused_at") != null) {
                Instant paused = instant(t.get("paused_at"));
                Duration pausedFor = Duration.between(paused, later(paused, now));
                // The checkpoint's deadline moves with the end (a pending one only).
                Object deadline = t.get("checkpoint_at") == null || t.get("checkpoint_status") != null ? t.get("checkpoint_at") : iso(instant(t.get("checkpoint_at")).plus(pausedFor));
                if (db.update("update board_tests set ends_at=?,checkpoint_at=?,paused_at=null where id=? and status='STARTED' and paused_at=? and ends_at is ?",
                        iso(instant(t.get("ends_at")).plus(pausedFor)), deadline, id, t.get("paused_at"), t.get("ends_at")) > 0) break;
            } else break;
        }
        return adminView(load(id));
    }

    /**
     * POST /api/admin/board/tests/{id}/finish: a running test now, with the last autosaved answers; the checks run now.
     */
    Map<String, Object> finishNow(long id) {
        Instant now = now();
        settle(now);
        var t = load(id);
        if ("STARTED".equals(t.get("status"))) {
            if (claim(id, Map.of(), now, null)) {
                log.info("Board test {} finished by the teacher", id);
                check(id);
            }
        } else if (!"FINISHED".equals(t.get("status")))
            throw new ApiError("BOARD_TEST_NOT_STARTED", "Тест не начат — вызов можно отменить");
        return adminView(load(id));
    }

    // ---------------------------------------------------------------- loading and helpers

    /**
     * PATCH /api/admin/board/tests/{id}: the teacher's final grade and comment, only the fields present; any time.
     */
    Map<String, Object> grade(long id, Map<String, Object> body) {
        load(id);
        if (body == null || !body.containsKey("finalGrade") && !body.containsKey("comment") && !body.containsKey("reportVisible"))
            throw new ApiError("INVALID_GRADE", "Нужны finalGrade, comment и/или reportVisible");
        if (body.containsKey("reportVisible")) {
            if (!(body.get("reportVisible") instanceof Boolean shown))
                throw new ApiError("INVALID_REPORT_VISIBLE", "reportVisible — true или false");
            db.update("update board_tests set report_visible=? where id=?", shown ? 1 : 0, id);
        }
        if (body.containsKey("finalGrade")) {
            Object value = body.get("finalGrade");
            String grade = value == null ? null : value.toString().strip();
            if (grade != null && !GRADES.contains(grade)) throw new ApiError("INVALID_GRADE", "Оценка — 2, 3, 4 или 5");
            db.update("update board_tests set final_grade=?,graded_at=? where id=?", grade, grade == null ? null : iso(now()), id);
        }
        if (body.containsKey("comment")) {
            Object value = body.get("comment");
            if (value != null && !(value instanceof String))
                throw new ApiError("INVALID_COMMENT", "Комментарий должен быть строкой");
            String comment = value == null || ((String) value).isBlank() ? null : ((String) value).strip();
            if (comment != null && comment.length() > COMMENT_MAX)
                throw new ApiError("INVALID_COMMENT", "Комментарий длиннее " + COMMENT_MAX + " символов");
            db.update("update board_tests set comment=? where id=?", comment, id);
        }
        return adminView(load(id));
    }

    /**
     * POST /api/admin/board/tests/{id}/assess: the LLM's assessment again.
     */
    Map<String, Object> reassess(long id) {
        var t = load(id);
        if (!"FINISHED".equals(t.get("status")) || t.get("results_json") == null)
            throw new ApiError("BOARD_TEST_NOT_CHECKED", "Тест ещё не сдан или не проверен");
        startAssessment(id);
        return adminView(load(id));
    }

    /** Running tests the teacher cancelled or deleted a moment ago: test id → {student, station, when}. The student's page and the station say «Тест отменён», not «Тест сдан». */
    private final java.util.concurrent.ConcurrentHashMap<Long, Object[]> removedTests = new java.util.concurrent.ConcurrentHashMap<>();

    private void rememberRemoved(Map<String, Object> t) {
        Instant now = now();
        removedTests.values().removeIf(v -> ((Instant) v[2]).isBefore(now.minus(ACTIVE_RECENT)));
        removedTests.put(((Number) t.get("id")).longValue(), new Object[]{t.get("user_id"), t.get("station_id"), now});
    }

    private Long removedTest(int field, Object owner) {
        if (owner == null) return null;
        Instant since = now().minus(ACTIVE_RECENT);
        return removedTests.entrySet().stream()
                .filter(e -> e.getValue()[field] != null && ((Number) e.getValue()[field]).longValue() == ((Number) owner).longValue() && !((Instant) e.getValue()[2]).isBefore(since))
                .map(Map.Entry::getKey).max(Long::compare).orElse(null);
    }

    /**
     * DELETE /api/admin/board/tests/{id}.
     */
    Map<String, Object> delete(long id) {
        var t = load(id);
        if ("STARTED".equals(t.get("status"))) rememberRemoved(t);
        db.update("delete from board_tests where id=?", id);
        return obj("deleted", true);
    }

    /**
     * GET /api/admin/board/tests/{id}.
     */
    Map<String, Object> test(long id) {
        settle();
        return adminView(load(id));
    }

    /**
     * GET /api/admin/board/journal: the group's tests of the course, newest first, and per student their final grades (oldest first), the attestations apart.
     */
    Map<String, Object> journal(String group, String language) {
        String name = group == null ? "" : group.strip();
        if (name.isEmpty() || count("select count(*) from users where role='STUDENT' and group_name=?", name) == 0 && count("select count(*) from board_tests where group_name=?", name) == 0)
            throw PairWork.groupNotFound();
        Language lang = course(name, language);
        settle();
        var tests = db.query("select b.id,b.user_id,u.display_name,b.called_at,b.status,b.final_grade,b.suggested_grade,b.format from board_tests b join users u on u.id=b.user_id where b.group_name=? and b.language=? order by b.called_at desc,b.id desc",
                             (rs, i) -> obj("id", rs.getLong(1), "userId", rs.getLong(2), "displayName", rs.getString(3), "calledAt", rs.getString(4), "status", rs.getString(5), "finalGrade", rs.getString(6), "suggestedGrade", rs.getString(7),
                                            "format", rs.getString(8)),
                             name, lang.name());
        Map<Long, String> people = new HashMap<>();
        Map<Long, List<String>> grades = new HashMap<>(), attestations = new HashMap<>();
        Map<Long, String> last = new HashMap<>();
        db.query("select id,display_name from users where role='STUDENT' and group_name=? union select u.id,u.display_name from board_tests b join users u on u.id=b.user_id where b.group_name=? and b.language=?",
                 (RowCallbackHandler) rs -> people.put(rs.getLong(1), rs.getString(2)), name, name, lang.name());
        db.query("select user_id,final_grade,started_at,format from board_tests where group_name=? and language=? and status='FINISHED' order by called_at,id",
                 (RowCallbackHandler) rs -> {
                     if (FORMAT_ATTESTATION.equals(rs.getString(4))) {
                         attestations.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2));
                         return;
                     }
                     grades.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2));
                     last.put(rs.getLong(1), rs.getString(3));
                 }, name, lang.name());
        var collator = collator();
        var students = people.entrySet().stream().sorted(Comparator.comparing((Map.Entry<Long, String> e) -> e.getValue() == null ? "" : e.getValue(), collator).thenComparing(Map.Entry::getKey))
                .map(e -> obj("userId", e.getKey(), "displayName", e.getValue(), "grades", grades.getOrDefault(e.getKey(), List.of()), "lastTestAt", last.get(e.getKey()),
                              "attestations", attestations.getOrDefault(e.getKey(), List.of()))).toList();
        return obj("group", name, "language", lang.name(), "tests", tests, "students", students);
    }

    private Map<String, Object> summary(Map<String, Object> t) {
        var assessment = t.get("assessment") instanceof Map<?, ?> a ? a.get("status") : null;
        var view = obj("id", t.get("id"), "userId", t.get("user_id"), "displayName", t.get("display_name"), "status", t.get("status"), "calledAt", t.get("called_at"),
                   "expiresAt", t.get("call_expires_at"), "startedAt", t.get("started_at"), "endsAt", t.get("ends_at"), "pausedAt", t.get("paused_at"), "finishedAt", t.get("finished_at"),
                   "suggestedGrade", t.get("suggested_grade"), "finalGrade", t.get("final_grade"), "assessmentStatus", assessment, "kinds", kinds(t), "durationSeconds", duration(t), "source", source(t),
                   "stationId", t.get("station_id"), "stationName", t.get("station_name"), "format", format(t));
        if (selection(t) != null && selection(t).containsKey("taskId")) view.put("bankTask", true);
        if (attestation(t)) {
            view.put("checkpoint", AttestationCheckpoint.view(t));
            view.put("progressAt", t.get("progress_at"));
        }
        return view;
    }

    /**
     * POST /api/admin/board/tests/{id}/items/{key}/accept: «засчитать» — the teacher counts an item the checks rejected as
     * right (accepted=false takes it back). The stored checks and the LLM's report stay as they were; the score, the floor,
     * the suggested grade and the student's report count the item as passed (an attestation: 100 points).
     */
    Map<String, Object> accept(long id, String key, boolean accepted) {
        var t = load(id);
        if (t.get("results_json") == null) throw new ApiError("BOARD_TEST_NOT_CHECKED", "Тест ещё не проверен");
        if (items(t).stream().noneMatch(item -> key.equals(itemKey(item)))) throw new NotFoundError("BOARD_ITEM_NOT_FOUND", "Задание не найдено");
        var keys = new LinkedHashSet<>(accepted(t));
        if (accepted) {
            boolean passed = results(t).stream().anyMatch(r -> key.equals(itemKey(r)) && Boolean.TRUE.equals(r.get("passed")));
            if (passed) throw new ApiError("BOARD_ITEM_PASSED", "Это задание и так прошло проверку");
            keys.add(key);
        } else keys.remove(key);
        db.update("update board_tests set accepted_items_json=? where id=?", keys.isEmpty() ? null : write(List.copyOf(keys)), id);
        t = load(id);
        db.update("update board_tests set suggested_grade=? where id=?", suggestedWithAccepted(t, items(t), results(t), (Map<?, ?>) t.get("assessment")), id);
        log.info("Board test {}: item {} {} by the teacher", id, key, accepted ? "accepted" : "no longer accepted");
        return adminView(load(id));
    }

    private Set<String> accepted(Map<String, Object> t) {
        return t.get("accepted_items_json") == null ? Set.of() : new LinkedHashSet<>(read((String) t.get("accepted_items_json"), new TypeReference<List<String>>() {
        }));
    }

    /** The checks as they count: an item the teacher accepted is passed. */
    private List<Map<String, Object>> counted(Map<String, Object> t, List<Map<String, Object>> results) {
        var keys = accepted(t);
        if (keys.isEmpty()) return results;
        return results.stream().map(r -> {
            if (!keys.contains(itemKey(r))) return r;
            var copy = new LinkedHashMap<>(r);
            copy.put("passed", true);
            return (Map<String, Object>) copy;
        }).toList();
    }

    /** An accepted attestation counts as a full solution (100 points), whatever the LLM's criteria gave. */
    private Map<?, ?> countedAssessment(Map<String, Object> t, Map<?, ?> assessment) {
        if (!attestation(t) || accepted(t).isEmpty()) return assessment;
        var copy = assessment == null ? new LinkedHashMap<Object, Object>() : new LinkedHashMap<Object, Object>(assessment);
        copy.put("status", "DONE");
        copy.put("attestationPoints", 100);
        return copy;
    }

    private String suggestedWithAccepted(Map<String, Object> t, List<Map<String, Object>> items, List<Map<String, Object>> results, Map<?, ?> assessment) {
        var counted = counted(t, results);
        var countedAssessment = countedAssessment(t, assessment);
        return attestation(t) && attestationPoints(countedAssessment) == null && grade(counted, countedAssessment) < 5
                ? null : String.valueOf(suggested(items, counted, countedAssessment));
    }

    /**
     * Everything for the teacher: the items with the solution and the task, the answers, checks, the score, runs, pace, grades.
     */
    private Map<String, Object> adminView(Map<String, Object> t) {
        var view = summary(t);
        String pace = (String) t.get("pace_status");
        view.put("login", t.get("login"));
        view.put("group", t.get("group_name"));
        view.put("language", t.get("language"));
        view.put("items", t.get("items_json") == null ? null : items(t));
        view.put("answers", t.get("answers_json") == null ? null : answers(t));
        view.put("results", t.get("results_json") == null ? null : results(t));
        view.put("score", t.get("results_json") == null ? null : score(counted(t, results(t)), countedAssessment(t, (Map<?, ?>) t.get("assessment"))));
        view.put("acceptedItems", List.copyOf(accepted(t)));
        view.put("runs", runs(t));
        view.put("paceStatus", pace);
        view.put("floor", floorView(items(t), t.get("results_json") == null ? null : scores(counted(t, results(t)), countedAssessment(t, (Map<?, ?>) t.get("assessment")))));
        view.put("ruleGrade", t.get("rule_grade"));
        view.put("assessment", t.get("assessment"));
        view.put("comment", t.get("comment"));
        view.put("gradedAt", t.get("graded_at"));
        view.put("reportVisible", visible(t));
        view.put("coverage", attestation(t) ? coverage(t) : null);
        return view;
    }

    private Map<String, Object> load(long id) {
        var rows = db.queryForList("select b.*,u.login,u.display_name from board_tests b join users u on u.id=b.user_id where b.id=?", id);
        if (rows.isEmpty()) throw new NotFoundError("BOARD_TEST_NOT_FOUND", "Тест не найден");
        var t = rows.getFirst();
        t.put("assessment", t.get("assessment_json") == null ? null : read((String) t.get("assessment_json"), new TypeReference<LinkedHashMap<String, Object>>() {
        }));
        return t;
    }

    /**
     * The student's own test; someone else's is «not found».
     */
    private Map<String, Object> own(long user, long id) {
        var t = load(id);
        if (((Number) t.get("user_id")).longValue() != user)
            throw new NotFoundError("BOARD_TEST_NOT_FOUND", "Тест не найден");
        return t;
    }

    /**
     * The test's items; an item the teacher removed (removedRevision) stays only in items_json, see allItems.
     */
    private List<Map<String, Object>> items(Map<String, Object> t) {
        return allItems(t).stream().filter(item -> !removed(item)).toList();
    }

    /**
     * Every item of items_json, the removed ones included: their tasks stay used, their keys taken (removeItem).
     */
    private List<Map<String, Object>> allItems(Map<String, Object> t) {
        return t.get("items_json") == null ? List.of() : read((String) t.get("items_json"), new TypeReference<List<Map<String, Object>>>() {
        });
    }

    private static boolean removed(Map<String, Object> item) {
        return item.get("removedRevision") != null;
    }

    private Map<String, Object> answers(Map<String, Object> t) {
        return t.get("answers_json") == null ? Map.of() : read((String) t.get("answers_json"), new TypeReference<LinkedHashMap<String, Object>>() {
        });
    }

    /**
     * The test's kinds in the canonical order (a row without them: all three).
     */
    private String titleOf(String skill) {
        return db.queryForList("select title from skills where code=?", String.class, skill).stream().findFirst().orElse(skill);
    }

    private List<String> kinds(Map<String, Object> t) {
        return t.get("kinds") == null ? BoardItems.ALL : read((String) t.get("kinds"), new TypeReference<List<String>>() {
        });
    }

    private int duration(Map<String, Object> t) {
        return t.get("duration_seconds") instanceof Number n ? n.intValue() : BoardItems.seconds(kinds(t));
    }

    private List<Map<String, Object>> results(Map<String, Object> t) {
        return read((String) t.get("results_json"), new TypeReference<List<Map<String, Object>>>() {
        });
    }

    private List<Map<String, Object>> runs(Map<String, Object> t) {
        return t.get("runs_json") == null ? List.of() : read((String) t.get("runs_json"), new TypeReference<List<Map<String, Object>>>() {
        });
    }

    private String existingGroup(String group) {
        String name = group == null ? "" : group.strip();
        if (name.isEmpty() || count("select count(*) from users where role='STUDENT' and group_name=?", name) == 0)
            throw PairWork.groupNotFound();
        return name;
    }

    /**
     * The course asked for, else the group's course (as «Работа на паре» suggests it).
     */
    private Language course(String group, String language) {
        if (language != null && !language.isBlank()) return Language.parse(language);
        return count("select count(*) from users where role='STUDENT' and group_name=?", group) == 0 ? Language.JAVA : Language.valueOf((String) pairs.course(group).get("language"));
    }

    private Instant now() {
        return clock.instant();
    }

    private int count(String sql, Object... params) {
        return db.queryForObject(sql, Integer.class, params);
    }

    private String write(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> T read(String text, TypeReference<T> type) {
        try {
            return json.readValue(text, type);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private record JsonSet(String sql, List<Object> params) {
    }

    /**
     * A task the test may use; story: «curated:<slug>:» for the bank's variants, null for a task that is a story of its own.
     */
    private record Candidate(
            long id, String skill, String title, String statement, String starter, Integer difficulty, boolean curated,
            String key, String reference, String wrongJson, String goalJson, String story
    ) {
        String storyOrTask() {
            return story == null ? "task:" + id : story;
        }
    }

    /**
     * A candidate that fits a kind; detail — the Bug (fix), the Parsons (parsons) or the added lines (code); rank — the kind's own preference, lower first.
     */
    private record Fit(Candidate task, Object detail, int rank) {
    }

    /**
     * The range of a test's topics: minimum — the first K topics of the course (the minimum for today), above — the
     * student's reached topics beyond it (course order). The order of topics per kind is in chooseItems.
     */
    record Range(List<String> minimum, List<String> above) {
        boolean ahead() {
            return !above.isEmpty();
        }

        /**
         * The topics to try for a kind, best first; taken — the topics of the test's other items (they go last).
         */
        List<String> order(String kind, List<String> taken, Random random) {
            var latest = new ArrayList<>(minimum);
            Collections.reverse(latest);
            var farthest = new ArrayList<>(above);
            Collections.reverse(farthest);
            var topics = new LinkedHashSet<String>();
            switch (kind) {
                case "code" -> {
                    topics.addAll(farthest);
                    topics.addAll(latest);
                }
                case "fix" -> {
                    // From the middle of the range above the minimum outwards, then the minimum from its end.
                    double middle = (above.size() - 1) / 2.0;
                    var byMiddle = new ArrayList<>(above);
                    byMiddle.sort(Comparator.comparingDouble(t -> Math.abs(above.indexOf(t) - middle)));
                    topics.addAll(byMiddle);
                    topics.addAll(latest);
                }
                default -> {
                    // The minimum: when ahead, its last PARSONS_LAST topics at random first; at or below it, an earlier topic than its
                    // last PACE_RECENT (which code and fix take) at random first; then the rest of the minimum from its end, then the
                    // topics above it from the nearest (without a plan: the student's topics from the earliest).
                    int split = Math.max(0, minimum.size() - (above.isEmpty() ? PACE_RECENT : PARSONS_LAST));
                    var head = new ArrayList<>(above.isEmpty() ? minimum.subList(0, split) : minimum.subList(split, minimum.size()));
                    Collections.shuffle(head, random);
                    topics.addAll(head);
                    topics.addAll(latest);
                    topics.addAll(above);
                }
            }
            var ordered = new ArrayList<String>(topics);
            ordered.removeAll(taken);
            ordered.addAll(taken.stream().filter(topics::contains).toList());
            return ordered;
        }
    }

    /**
     * The minimum for today of a group: the first K topics of the course (in its order), K — the group's plan line today
     * (ProgressAnalytics.plan: from the group's first lesson in the course to the session). Null without a plan.
     */
    record PacePlan(List<String> topics, int total, LocalDate start, LocalDate session) {
    }

    /**
     * A task of the attestation pool; covers — it covers the course's topics 1…covers (its own topic is the last).
     */
    private record Option(
            long id, String skill, String title, String statement, String starter, String reference, String key,
            int covers
    ) {
    }
}
