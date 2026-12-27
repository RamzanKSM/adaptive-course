package ru.teacherstaff.adaptive;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;

/**
 * LLM settings an admin can change at runtime, stored in app_settings. Environment values are the defaults until
 * an admin overrides them.
 * <ul>
 *   <li>model and reasoning effort per purpose (chat, task generation incl. repair, explanations, and REVIEW — whether a
 *       «calculate» task's answer was really calculated);</li>
 *   <li>whether students in hard mode may use the assistant;</li>
 *   <li>whether answers and reasoning are written to the log: for generation and, separately, for chat (which
 *       contains students' messages and code);</li>
 *   <li>rate limits, independent of each other: assistant (chat) messages per student per hour (spread evenly: one
 *       message per 3600 / limit seconds, unused ones don't pile up) and per day;
 *       course-wide generations per hour of tasks (incl. repairs) and, separately, of explanations (lectures). The whole
 *       course. 0 means no limit. Usage is counted from llm_calls, so limits survive restarts.</li>
 * </ul>
 */
@Component
class LlmSettings {
    static final List<String> EFFORT_PURPOSES = List.of("CHAT", "TASK", "EXPLANATION", "REVIEW");
    /**
     * Used when the model's own list cannot be read: levels every reasoning model accepts.
     */
    static final List<String> FALLBACK_EFFORTS = List.of("low", "medium", "high");
    static final List<String> LIMIT_KEYS = List.of("chatPerHour", "chatPerDay", "tasksPerHour", "explanationsPerHour", "reviewsPerHour");
    private static final Map<String, Integer> LIMIT_MAX = Map.of("chatPerHour", 1000, "chatPerDay", 10_000, "tasksPerHour", 10_000, "explanationsPerHour", 10_000, "reviewsPerHour", 1000);
    private static final List<String> LOGGING_KEYS = List.of("generation", "chat", "review");

    private final JdbcTemplate db;
    private final Map<String, String> defaultEfforts;
    private final Map<String, Integer> defaultLimits;
    private final Map<String, String> defaultModels;
    private final List<String> extraModels;
    private final boolean defaultLogGeneration, defaultLogChat, defaultLogReview;
    private final boolean defaultHardModeChat;

    LlmSettings(JdbcTemplate db,
                @Value("${app.llm.model}") String defaultModel,
                @Value("${app.llm.model-chat:}") String chatModel,
                @Value("${app.llm.model-task:}") String taskModel,
                @Value("${app.llm.model-explanation:}") String explanationModel,
                @Value("${app.llm.model-review:}") String reviewModel,
                @Value("${app.llm.log-generation:true}") boolean logGeneration,
                @Value("${app.llm.log-chat:false}") boolean logChat,
                @Value("${app.llm.log-review:false}") boolean logReview,
                @Value("${app.hard-mode.chat:true}") boolean hardModeChat,
                @Value("${app.llm.extra-models:gpt-5.6-terra}") String extraModels,
                @Value("${app.llm.reasoning-effort:medium}") String fallback,
                @Value("${app.llm.reasoning-effort-chat:low}") String chat,
                @Value("${app.llm.reasoning-effort-task:high}") String task,
                @Value("${app.llm.reasoning-effort-explanation:medium}") String explanation,
                @Value("${app.llm.reasoning-effort-review:medium}") String review,
                @Value("${app.llm.limits.chat-per-hour:30}") int chatPerHour,
                @Value("${app.llm.limits.chat-per-day:150}") int chatPerDay,
                @Value("${app.llm.limits.tasks-per-hour:100}") int tasksPerHour,
                @Value("${app.llm.limits.explanations-per-hour:30}") int explanationsPerHour,
                @Value("${app.llm.limits.reviews-per-hour:60}") int reviewsPerHour) {
        this.db = db;
        this.defaultModels = Map.of("CHAT", or(chatModel, defaultModel), "TASK", or(taskModel, defaultModel), "EXPLANATION", or(explanationModel, defaultModel), "REVIEW", or(reviewModel, defaultModel));
        this.defaultLogGeneration = logGeneration;
        this.defaultLogChat = logChat;
        this.defaultLogReview = logReview;
        this.defaultHardModeChat = hardModeChat;
        this.extraModels = Arrays.stream(extraModels.split(",")).map(String::strip).filter(m -> !m.isEmpty()).distinct().toList();
        this.defaultEfforts = Map.of("CHAT", or(chat, fallback), "TASK", or(task, fallback), "EXPLANATION", or(explanation, fallback), "REVIEW", or(review, fallback));
        this.defaultLimits = Map.of("chatPerHour", chatPerHour, "chatPerDay", chatPerDay, "tasksPerHour", tasksPerHour, "explanationsPerHour", explanationsPerHour, "reviewsPerHour", reviewsPerHour);
    }

    private static String or(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    /**
     * Purposes share settings in pairs: a task repair is task generation.
     */
    private static String key(String purpose) {
        return "TASK_REPAIR".equals(purpose) ? "TASK" : "TRANSLATION".equals(purpose) ? "EXPLANATION" : purpose;
    }

    /**
     * The model for this purpose; llm_model is the single model saved before models were set per purpose.
     */
    String model(String purpose) {
        String k = key(purpose);
        return stored("llm_model_" + k).or(() -> stored("llm_model")).orElse(defaultModels.getOrDefault(k, defaultModels.get("TASK")));
    }

    /**
     * The chat model, shown as "the" model in statuses.
     */
    String model() {
        return model("CHAT");
    }

    Map<String, String> models() {
        var map = new LinkedHashMap<String, String>();
        for (String p : EFFORT_PURPOSES) map.put(p, model(p));
        return map;
    }

    Map<String, String> defaultModels() {
        var map = new LinkedHashMap<String, String>();
        for (String p : EFFORT_PURPOSES) map.put(p, defaultModels.get(p));
        return map;
    }

    /**
     * Whether this turn's answer and reasoning go to the log. Chat and review are separate: they contain students' messages and code.
     */
    boolean logOutput(String purpose) {
        return switch (key(purpose)) {
            case "CHAT" -> flag("llm_log_chat", defaultLogChat);
            case "REVIEW" -> flag("llm_log_review", defaultLogReview);
            default -> flag("llm_log_generation", defaultLogGeneration);
        };
    }

    Map<String, Boolean> logging() {
        return Map.of("generation", flag("llm_log_generation", defaultLogGeneration), "chat", flag("llm_log_chat", defaultLogChat), "review", flag("llm_log_review", defaultLogReview));
    }

    Map<String, Boolean> defaultLogging() {
        return Map.of("generation", defaultLogGeneration, "chat", defaultLogChat, "review", defaultLogReview);
    }

    /**
     * Whether students in hard mode may ask the assistant; task generation is not affected.
     */
    boolean hardModeChat() {
        return flag("hard_mode_chat", defaultHardModeChat);
    }

    boolean defaultHardModeChat() {
        return defaultHardModeChat;
    }

    private boolean flag(String key, boolean fallback) {
        return stored(key).map(Boolean::parseBoolean).orElse(fallback);
    }

    /**
     * Models always offered in the admin even if the App Server does not list them (APP_LLM_EXTRA_MODELS).
     */
    List<String> extraModels() {
        return extraModels;
    }

    /**
     * TASK_REPAIR uses the task generation level.
     */
    String effort(String purpose) {
        String k = key(purpose);
        return stored("llm_effort_" + k).orElse(defaultEfforts.getOrDefault(k, defaultEfforts.get("TASK")));
    }

    Map<String, String> efforts() {
        var map = new LinkedHashMap<String, String>();
        for (String p : EFFORT_PURPOSES) map.put(p, effort(p));
        return map;
    }

    Map<String, String> defaultEfforts() {
        var map = new LinkedHashMap<String, String>();
        for (String p : EFFORT_PURPOSES) map.put(p, defaultEfforts.get(p));
        return map;
    }

    int limit(String key) {
        return stored("llm_limit_" + key).map(Integer::parseInt).orElse(defaultLimits.get(key));
    }

    Map<String, Integer> limits() {
        var map = new LinkedHashMap<String, Integer>();
        for (String k : LIMIT_KEYS) map.put(k, limit(k));
        return map;
    }

    Map<String, Integer> defaultLimits() {
        var map = new LinkedHashMap<String, Integer>();
        for (String k : LIMIT_KEYS) map.put(k, defaultLimits.get(k));
        return map;
    }

    /**
     * Validates everything first, then saves; an invalid value changes nothing. A changed model must be one of
     * offeredModels (empty when the list is unknown: then models cannot change). Each purpose's level is checked
     * against the levels of the model it will run on.
     */
    void update(Map<String, String> models, Map<String, String> efforts, Map<String, Integer> limits, Map<String, Boolean> logging, Boolean hardModeChat,
                Set<String> offeredModels, Function<String, List<String>> effortsOfModel) {
        for (var map : Arrays.asList(models, efforts))
            if (map != null) for (String purpose : map.keySet())
                if (!EFFORT_PURPOSES.contains(purpose))
                    throw new ApiError("INVALID_SETTING", "Неизвестное назначение: " + purpose);
        if (models != null) for (var m : models.entrySet()) {
            if (m.getValue() == null || m.getValue().isBlank())
                throw new ApiError("INVALID_SETTING", "Модель не выбрана");
            if (!m.getValue().equals(model(m.getKey())) && !offeredModels.contains(m.getValue()))
                throw new ApiError(offeredModels.isEmpty() ? "MODELS_UNAVAILABLE" : "INVALID_SETTING", offeredModels.isEmpty()
                        ? "Список моделей сейчас недоступен — модель можно сменить, когда LLM включена и App Server отвечает"
                        : "Модель «" + m.getValue() + "» недоступна в App Server");
        }
        for (String purpose : EFFORT_PURPOSES) {
            String model = models != null && models.containsKey(purpose) ? models.get(purpose) : model(purpose);
            String effort = efforts != null && efforts.containsKey(purpose) ? efforts.get(purpose) : effort(purpose);
            boolean touched = models != null && models.containsKey(purpose) || efforts != null && efforts.containsKey(purpose);
            if (touched && !effortsOfModel.apply(model).contains(effort))
                throw new ApiError("INVALID_SETTING", "Модель " + model + " не поддерживает уровень размышлений «" + effort + "»");
        }
        if (limits != null) for (var l : limits.entrySet()) {
            if (!LIMIT_KEYS.contains(l.getKey()))
                throw new ApiError("INVALID_SETTING", "Неизвестный лимит: " + l.getKey());
            if (l.getValue() == null || l.getValue() < 0 || l.getValue() > LIMIT_MAX.get(l.getKey()))
                throw new ApiError("INVALID_SETTING", "Лимит должен быть от 0 до " + LIMIT_MAX.get(l.getKey()));
        }
        if (logging != null) for (var e : logging.entrySet())
            if (!LOGGING_KEYS.contains(e.getKey()) || e.getValue() == null)
                throw new ApiError("INVALID_SETTING", "Неизвестная настройка логирования: " + e.getKey());
        if (models != null) models.forEach((purpose, value) -> save("llm_model_" + purpose, value));
        if (efforts != null) efforts.forEach((purpose, value) -> save("llm_effort_" + purpose, value));
        if (logging != null) logging.forEach((k, v) -> save("llm_log_" + k, String.valueOf(v)));
        if (hardModeChat != null) save("hard_mode_chat", String.valueOf(hardModeChat));
        if (limits != null) limits.forEach((key, value) -> save("llm_limit_" + key, String.valueOf(value)));
    }

    /** Messages a student may send to the assistant one after another before the pause (owner, 2026-12-27). */
    static final int CHAT_BURST = 3;

    ChatQuota chatQuota(long userId) {
        int hourLimit = limit("chatPerHour"), dayLimit = limit("chatPerDay");
        int hourUsed = count("select count(*) from llm_calls where user_id=? and purpose='CHAT' and created_at>=datetime('now','-1 hour')", userId);
        int dayUsed = count("select count(*) from llm_calls where user_id=? and purpose='CHAT' and created_at>=datetime('now','-1 day')", userId);
        long interval = chatInterval(hourLimit), retry = 0;
        int left = CHAT_BURST;
        // Up to CHAT_BURST messages in a row, then one per interval (3600 / the hourly limit): a bucket of CHAT_BURST messages
        // that refills one per interval, replayed from the day's calls. The hourly limit itself stays a cap on top of it.
        if (interval > 0) {
            var ages = db.queryForList("select cast(strftime('%s','now') - strftime('%s', created_at) as integer) from llm_calls where user_id=? and purpose='CHAT' and created_at>=datetime('now','-1 day') order by created_at",
                                       Long.class, userId);
            double tokens = chatTokens(ages, interval);
            if (tokens < 1) retry = (long) Math.ceil((1 - tokens) * interval);
            left = (int) Math.floor(tokens + 1e-9);
            if (hourUsed >= hourLimit) {
                retry = Math.max(retry, secondsUntilFree(userId, "-1 hour", hourLimit, 3600));
                left = 0;
            }
        }
        // Rolling day window: the wait ends when the oldest call that still counts leaves the window.
        if (dayLimit > 0 && dayUsed >= dayLimit) {
            retry = Math.max(retry, secondsUntilFree(userId, "-1 day", dayLimit, 86_400));
            left = 0;
        }
        return new ChatQuota(hourUsed, hourLimit, dayUsed, dayLimit, interval, retry, CHAT_BURST, Math.max(0, left));
    }

    /**
     * Messages left in the bucket now: full (CHAT_BURST) before the first call, each call takes one, and it refills one per
     * interval up to CHAT_BURST. ages — seconds since each call, oldest first.
     */
    static double chatTokens(java.util.List<Long> ages, long interval) {
        double tokens = CHAT_BURST;
        Long previous = null;
        for (Long age : ages) {
            if (age == null) continue;
            if (previous != null) tokens = Math.min(CHAT_BURST, tokens + (previous - age) / (double) interval);
            tokens -= 1;
            previous = age;
        }
        if (previous != null) tokens = Math.min(CHAT_BURST, tokens + Math.max(0, previous) / (double) interval);
        return tokens;
    }

    /**
     * Seconds between a student's assistant messages: 3600 / the hourly limit, rounded up (15 → 4 min); 0 — no limit.
     */
    static long chatInterval(int hourLimit) {
        return hourLimit <= 0 ? 0 : (3600L + hourLimit - 1) / hourLimit;
    }

    private long secondsUntilFree(long userId, String window, int limit, long windowSeconds) {
        Long age = db.queryForObject("select cast(strftime('%s','now') - strftime('%s', created_at) as integer) from llm_calls where user_id=? and purpose='CHAT' and created_at>=datetime('now',?) order by created_at desc limit 1 offset ?",
                                     Long.class, userId, window, limit - 1);
        return Math.max(1, windowSeconds - (age == null ? 0 : age));
    }

    /**
     * Course-wide budget for generating tasks (new ones and repairs of old ones) in the last hour; chat does not count.
     */
    boolean taskGenerationAllowed() {
        int limit = limit("tasksPerHour");
        return limit == 0 || tasksLastHour() < limit;
    }

    /**
     * Course-wide budget for generating topic explanations (lectures) in the last hour; separate from tasks and chat.
     */
    boolean explanationGenerationAllowed() {
        int limit = limit("explanationsPerHour");
        return limit == 0 || explanationsLastHour() < limit;
    }

    /**
     * Per student: LLM checks of «calculate» answers in the last hour. Over the limit the syntax tree decides instead.
     */
    boolean reviewAllowed(long userId) {
        int limit = limit("reviewsPerHour");
        return limit == 0 || reviewsLastHour(userId) < limit;
    }

    int reviewsLastHour(long userId) {
        return count("select count(*) from llm_calls where user_id=? and purpose='REVIEW' and created_at>=datetime('now','-1 hour')", userId);
    }

    int tasksLastHour() {
        return count("select count(*) from llm_calls where purpose in ('TASK','TASK_REPAIR') and created_at>=datetime('now','-1 hour')");
    }

    int explanationsLastHour() {
        return count("select count(*) from llm_calls where purpose='EXPLANATION' and created_at>=datetime('now','-1 hour')");
    }

    private Optional<String> stored(String key) {
        return db.queryForList("select value from app_settings where key=?", String.class, key).stream().findFirst();
    }

    private void save(String key, String value) {
        db.update("insert into app_settings(key,value) values(?,?) on conflict(key) do update set value=excluded.value", key, value);
    }

    private int count(String sql, Object... args) {
        return db.queryForObject(sql, Integer.class, args);
    }

    /**
     * How much of the student's chat allowance is used; retryAfterSeconds is set only when a limit is reached; left — messages
     * that can go now one after another (at most burst).
     */
    record ChatQuota(int hourUsed, int hourLimit, int dayUsed, int dayLimit, long intervalSeconds, long retryAfterSeconds, int burst, int left) {
        boolean allowed() {
            return retryAfterSeconds == 0;
        }

        Map<String, Object> view() {
            var m = new LinkedHashMap<String, Object>();
            m.put("hourUsed", hourUsed);
            m.put("hourLimit", hourLimit);
            m.put("dayUsed", dayUsed);
            m.put("dayLimit", dayLimit);
            m.put("intervalSeconds", intervalSeconds);
            m.put("retryAfterSeconds", retryAfterSeconds);
            m.put("burst", burst);
            m.put("left", left);
            return m;
        }
    }
}
