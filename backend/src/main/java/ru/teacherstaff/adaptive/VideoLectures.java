package ru.teacherstaff.adaptive;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * Video lectures (V62, owner 2026-12-23). The teacher uploads a video in «Видеолекции» (the file as the raw body of a PUT,
 * streamed to disk — never held in memory), gives it a title, a course and the topics it explains. A student whose current
 * task is on one of those topics is offered the video beside the lecture; watching is optional and never changes progress.
 * Files are served only to signed-in users, with HTTP Range (Spring answers 206 for a Resource), so the player can seek.
 * Each student's place in a video is kept (video_views), so the next opening continues there; the teacher sees per video
 * who opened and who watched it to the end, by group. Students never see anybody else's views.
 * Not offered while the student's attestation, practice attestation or a board test runs.
 */
@RestController
class VideoLectures {
    private static final Logger log = LoggerFactory.getLogger(VideoLectures.class);
    private static final SecureRandom random = new SecureRandom();
    /** A video counts as watched when its end was reached and at least this share of it was actually played. */
    static final double WATCHED_SHARE = 0.7;
    private static final long MAX_SUBTITLES_BYTES = 2L << 20;
    private final JdbcTemplate db;
    private final Clock clock;
    private final BoardTests boardTests;
    private final Path dir;
    private final long maxUploadBytes;

    VideoLectures(JdbcTemplate db, Clock clock, BoardTests boardTests, @Value("${app.video.dir:}") String dir,
                  @Value("${spring.datasource.url}") String databaseUrl, @Value("${app.video.max-upload-mb:4096}") long maxUploadMb) {
        this.db = db;
        this.clock = clock;
        this.boardTests = boardTests;
        this.dir = videoDir(dir, databaseUrl);
        this.maxUploadBytes = maxUploadMb << 20;
    }

    /**
     * APP_VIDEO_DIR, otherwise «videos» beside the database file (in Docker: /app/data/videos, inside the adaptive-data volume).
     */
    static Path videoDir(String configured, String databaseUrl) {
        if (configured != null && !configured.isBlank()) return Path.of(configured.trim()).toAbsolutePath();
        String file = databaseUrl.replaceFirst("^jdbc:sqlite:", "").replaceFirst("^file:", "").replaceFirst("\\?.*$", "");
        Path db = Path.of(file).toAbsolutePath();
        return (databaseUrl.contains("mode=memory") || db.getParent() == null ? Path.of(System.getProperty("java.io.tmpdir"), "rmzn-videos-" + file.replaceAll("\\W", "")) : db.getParent().resolve("videos"));
    }

    Path dir() {
        return dir;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> user(HttpServletRequest r) {
        var u = (Map<String, Object>) r.getAttribute("user");
        if (u == null) throw new ApiError("UNAUTHORIZED", "Нужно войти");
        return u;
    }

    private static boolean isAdmin(Map<String, Object> u) {
        return "ADMIN".equals(u.get("role"));
    }

    private static long id(Map<String, Object> u) {
        return ((Number) u.get("id")).longValue();
    }

    private static long admin(HttpServletRequest r) {
        var u = user(r);
        if (!isAdmin(u)) throw new ApiError("FORBIDDEN", "Нужна роль ADMIN");
        return id(u);
    }

    private String now() {
        return Instant.now(clock).toString();
    }

    // ---------------------------------------------------------------- student side

    /**
     * Why videos are not offered to this student now: an attestation, a practice attestation or a board test runs; null — offered.
     */
    String busy(long user) {
        try {
            boardTests.requireNoAttestation(user);
        } catch (ApiError e) {
            return e.code;
        }
        if (count("select count(*) from topic_retakes where user_id=? and kind='ATTESTATION' and finished_at is null", user) > 0) return "PRACTICE_RUNNING";
        if (count("select count(*) from board_tests where user_id=? and status='STARTED'", user) > 0) return "BOARD_TEST_RUNNING";
        return null;
    }

    /**
     * Active, uploaded videos on a topic, each with this student's place in it. GET /api/videos?skill=CODE
     */
    @GetMapping("/api/videos")
    Map<String, Object> forSkill(@RequestParam String skill, HttpServletRequest r) {
        var u = user(r);
        long user = id(u);
        String busy = isAdmin(u) ? null : busy(user);
        if (busy != null) return Map.of("videos", List.of(), "reason", busy);
        var result = new ArrayList<Map<String, Object>>();
        for (var row : db.queryForList("""
                select v.id,v.title,v.description,v.duration_seconds,v.subtitles_file,v.uploaded_at,w.position_seconds,w.completed_at,w.opened_at from videos v
                join video_skills s on s.video_id=v.id and s.skill_code=?
                left join video_views w on w.video_id=v.id and w.user_id=?
                where v.active=1 and v.file_name is not null order by v.id""", skill, user)) {
            var video = new LinkedHashMap<String, Object>();
            video.put("id", row.get("id"));
            video.put("title", row.get("title"));
            video.put("description", row.get("description"));
            video.put("durationSeconds", row.get("duration_seconds"));
            video.put("subtitles", row.get("subtitles_file") != null);
            video.put("version", row.get("uploaded_at"));
            video.put("position", row.get("position_seconds") == null ? 0 : row.get("position_seconds"));
            video.put("opened", row.get("opened_at") != null);
            video.put("completed", row.get("completed_at") != null);
            result.add(video);
        }
        return Map.of("videos", result);
    }

    private Map<String, Object> video(long id) {
        var rows = db.queryForList("select * from videos where id=?", id);
        if (rows.isEmpty()) throw new NotFoundError("VIDEO_NOT_FOUND", "Видео не найдено");
        return rows.getFirst();
    }

    /**
     * A video a student may watch now: active and uploaded, and no test running. Admins see every uploaded video.
     */
    private Map<String, Object> watchable(long id, Map<String, Object> u) {
        var v = video(id);
        if (!isAdmin(u)) {
            if (((Number) v.get("active")).intValue() == 0) throw new NotFoundError("VIDEO_NOT_FOUND", "Видео не найдено");
            String busy = busy(id(u));
            if (busy != null) throw new ApiError(busy, "Видео откроются, когда закончится проверочная работа");
        }
        return v;
    }

    /**
     * The video file with Range support (206 Partial Content), for the HTML video element; the session cookie (path /api) comes with it.
     */
    @GetMapping("/api/videos/{id}/file")
    ResponseEntity<Resource> file(@PathVariable long id, HttpServletRequest r) {
        var v = watchable(id, user(r));
        Path path = stored(v.get("file_name"));
        if (path == null) throw new NotFoundError("VIDEO_NOT_UPLOADED", "Файл видео ещё не загружен");
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("video/mp4"))
                .cacheControl(CacheControl.maxAge(Duration.ofHours(6)).cachePrivate())
                .lastModified(path.toFile().lastModified())
                .body(new FileSystemResource(path));
    }

    @GetMapping("/api/videos/{id}/subtitles")
    ResponseEntity<Resource> subtitles(@PathVariable long id, HttpServletRequest r) {
        var v = watchable(id, user(r));
        Path path = stored(v.get("subtitles_file"));
        if (path == null) throw new NotFoundError("SUBTITLES_NOT_FOUND", "Субтитров нет");
        return ResponseEntity.ok().contentType(new MediaType("text", "vtt", StandardCharsets.UTF_8))
                .cacheControl(CacheControl.noCache().cachePrivate()).body(new FileSystemResource(path));
    }

    /**
     * A file of this video's folder that exists; null — none.
     */
    private Path stored(Object name) {
        if (!(name instanceof String n) || n.isBlank()) return null;
        Path path = dir.resolve(n).normalize();
        return path.startsWith(dir) && Files.isRegularFile(path) ? path : null;
    }

    /**
     * The player reports where it is. body: position (seconds), played (seconds played since the previous report; seeking
     * is not playing), opened (true — the player was just opened), ended (the video reached its end). Admins: nothing stored.
     */
    @PostMapping("/api/videos/{id}/progress")
    @Transactional
    Map<String, Object> progress(@PathVariable long id, @RequestBody Map<String, Object> b, HttpServletRequest r) {
        var u = user(r);
        var v = watchable(id, u);
        if (isAdmin(u)) return Map.of("position", 0, "completed", false);
        long user = id(u);
        double duration = v.get("duration_seconds") instanceof Number d ? d.doubleValue() : 0;
        double position = Math.max(0, number(b.get("position")));
        if (duration > 0) position = Math.min(position, duration);
        boolean ended = Boolean.TRUE.equals(b.get("ended"));
        boolean opened = Boolean.TRUE.equals(b.get("opened"));
        String now = now();
        var rows = db.queryForList("select * from video_views where user_id=? and video_id=?", user, id);
        if (rows.isEmpty()) {
            db.update("insert into video_views(user_id,video_id,opened_at,last_seen_at,opens) values(?,?,?,?,1)", user, id, now, now);
            rows = db.queryForList("select * from video_views where user_id=? and video_id=?", user, id);
            opened = false;
            log.info("Video {} opened for the first time", id);
        }
        var w = rows.getFirst();
        // Played time can't exceed twice the wall time since the previous report (the player's 2× speed) plus slack for
        // network delays, nor four minutes.
        double since = Duration.between(Instant.parse((String) w.get("last_seen_at")), Instant.now(clock)).toMillis() / 1000.0;
        double played = Math.max(0, Math.min(number(b.get("played")), Math.min(240, 2 * Math.max(0, since) + 10)));
        double watched = ((Number) w.get("watched_seconds")).doubleValue() + played;
        if (duration > 0) watched = Math.min(watched, duration);
        double max = Math.max(((Number) w.get("max_position_seconds")).doubleValue(), ended && duration > 0 ? duration : position);
        boolean completed = w.get("completed_at") != null || completed(duration, max, watched);
        // A video watched to the end starts from the beginning next time.
        double resume = ended || (duration > 0 && position >= duration - 2) ? 0 : position;
        db.update("update video_views set last_seen_at=?, opens=opens+?, position_seconds=?, max_position_seconds=?, watched_seconds=?, completed_at=coalesce(completed_at,?) where user_id=? and video_id=?",
                now, opened ? 1 : 0, resume, max, watched, completed ? now : null, user, id);
        if (completed && w.get("completed_at") == null) log.info("Video {} watched to the end", id);
        return Map.of("position", resume, "completed", completed);
    }

    static boolean completed(double duration, double maxPosition, double watched) {
        return duration > 0 && maxPosition >= duration - Math.max(3, duration * 0.03) && watched >= duration * WATCHED_SHARE;
    }

    private static double number(Object value) {
        return value instanceof Number n && Double.isFinite(n.doubleValue()) ? n.doubleValue() : 0;
    }

    private int count(String sql, Object... params) {
        Integer n = db.queryForObject(sql, Integer.class, params);
        return n == null ? 0 : n;
    }

    // ---------------------------------------------------------------- teacher side

    /**
     * Every video with its topics and views (opened / watched by students), the course topics to choose from and the disk.
     */
    @GetMapping("/api/admin/videos")
    Map<String, Object> list(HttpServletRequest r) {
        admin(r);
        var result = new LinkedHashMap<String, Object>();
        result.put("videos", db.queryForList("select id from videos order by language, id", Long.class).stream().map(this::describe).toList());
        result.put("skills", skills());
        var storage = new LinkedHashMap<String, Object>();
        storage.put("dir", dir.toString());
        try {
            Files.createDirectories(dir);
            storage.put("freeBytes", Files.getFileStore(dir).getUsableSpace());
        } catch (IOException e) {
            storage.put("freeBytes", null);
        }
        storage.put("maxUploadBytes", maxUploadBytes);
        result.put("storage", storage);
        return result;
    }

    /**
     * Course topics: code, title, course, diagnostic block and the topic's number in its course (as in «Прогресс»).
     */
    List<Map<String, Object>> skills() {
        var result = new ArrayList<Map<String, Object>>();
        var numbers = new HashMap<String, Integer>();
        for (var row : db.queryForList("select code,title,language,block_no from skills order by language, sort_order, id")) {
            var skill = new LinkedHashMap<String, Object>();
            skill.put("code", row.get("code"));
            skill.put("title", row.get("title"));
            skill.put("language", row.get("language"));
            skill.put("block", row.get("block_no"));
            skill.put("number", numbers.merge((String) row.get("language"), 1, Integer::sum));
            result.add(skill);
        }
        return result;
    }

    Map<String, Object> describe(long id) {
        var v = video(id);
        var result = new LinkedHashMap<String, Object>();
        result.put("id", v.get("id"));
        result.put("language", v.get("language"));
        result.put("title", v.get("title"));
        result.put("description", v.get("description"));
        result.put("active", ((Number) v.get("active")).intValue() == 1);
        result.put("uploaded", stored(v.get("file_name")) != null);
        result.put("fileName", v.get("file_name"));
        result.put("durationSeconds", v.get("duration_seconds"));
        result.put("sizeBytes", v.get("size_bytes"));
        result.put("uploadedAt", v.get("uploaded_at"));
        result.put("subtitles", v.get("subtitles_file") != null);
        result.put("createdAt", v.get("created_at"));
        result.put("skills", db.queryForList("select vs.skill_code from video_skills vs join skills s on s.code=vs.skill_code where vs.video_id=? order by s.sort_order", String.class, id));
        result.put("opened", count("select count(*) from video_views w join users u on u.id=w.user_id where w.video_id=? and u.role='STUDENT'", id));
        result.put("completed", count("select count(*) from video_views w join users u on u.id=w.user_id where w.video_id=? and u.role='STUDENT' and w.completed_at is not null", id));
        return result;
    }

    record Meta(String language, String title, String description, List<String> skills, Boolean active) {
    }

    /**
     * Fields of a create or edit body; null — not given. Topics must belong to the video's course.
     */
    private Meta meta(Map<String, Object> b, String currentLanguage) {
        String language = b.containsKey("language") ? Language.parse((String) b.get("language")).name() : null;
        String title = null;
        if (b.containsKey("title")) {
            title = b.get("title") instanceof String t ? t.trim().replaceAll("\\s+", " ") : "";
            if (title.isEmpty()) throw new ApiError("INVALID_VIDEO", "Укажи название ролика");
            if (title.length() > 200) throw new ApiError("INVALID_VIDEO", "Название длиннее 200 символов");
        }
        String description = null;
        if (b.containsKey("description")) {
            description = b.get("description") instanceof String d ? d.trim() : "";
            if (description.length() > 2000) throw new ApiError("INVALID_VIDEO", "Описание длиннее 2000 символов");
        }
        List<String> skills = null;
        if (b.containsKey("skills")) {
            String lang = language != null ? language : currentLanguage;
            var known = new HashSet<>(db.queryForList("select code from skills where language=?", String.class, lang));
            skills = new ArrayList<>();
            if (b.get("skills") instanceof List<?> list) for (Object s : list) {
                if (!(s instanceof String code) || !known.contains(code))
                    throw new ApiError("INVALID_VIDEO", "Тема " + s + " не из курса " + Language.valueOf(lang).title);
                if (!skills.contains(code)) skills.add(code);
            }
        }
        Boolean active = b.get("active") instanceof Boolean a ? a : null;
        return new Meta(language, title, description, skills, active);
    }

    /**
     * body: title, language (JAVA, PYTHON), description?, skills? (topic codes), active? (default true). The file comes next by PUT …/file.
     */
    @PostMapping("/api/admin/videos")
    @Transactional
    Map<String, Object> create(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        long admin = admin(r);
        if (!b.containsKey("title")) throw new ApiError("INVALID_VIDEO", "Укажи название ролика");
        if (!b.containsKey("language")) throw new ApiError("INVALID_VIDEO", "Выбери курс");
        var m = meta(b, null);
        long id = db.queryForObject("insert into videos(language,title,description,active,created_at,created_by) values(?,?,?,?,?,?) returning id", Long.class,
                m.language(), m.title(), m.description() == null ? "" : m.description(), m.active() == null || m.active() ? 1 : 0, now(), admin);
        if (m.skills() != null) setSkills(id, m.skills());
        log.info("Video {} «{}» ({}) created by admin {}, topics {}", id, m.title(), m.language(), admin, m.skills());
        return describe(id);
    }

    private void setSkills(long id, List<String> skills) {
        db.update("delete from video_skills where video_id=?", id);
        for (String code : skills) db.update("insert into video_skills(video_id,skill_code) values(?,?)", id, code);
    }

    /**
     * Changes only the fields given: title, description, language, skills, active (false — hidden from students).
     * A new course drops the topics of the old one unless skills are given too.
     */
    @PatchMapping("/api/admin/videos/{id}")
    @Transactional
    Map<String, Object> update(@PathVariable long id, @RequestBody Map<String, Object> b, HttpServletRequest r) {
        long admin = admin(r);
        var v = video(id);
        var m = meta(b, (String) v.get("language"));
        if (m.title() != null) db.update("update videos set title=? where id=?", m.title(), id);
        if (m.description() != null) db.update("update videos set description=? where id=?", m.description(), id);
        if (m.active() != null) db.update("update videos set active=? where id=?", m.active() ? 1 : 0, id);
        if (m.language() != null && !m.language().equals(v.get("language"))) {
            db.update("update videos set language=? where id=?", m.language(), id);
            if (m.skills() == null) db.update("delete from video_skills where video_id=?", id);
        }
        if (m.skills() != null) setSkills(id, m.skills());
        log.info("Video {} changed by admin {}: {}", id, admin, b.keySet());
        return describe(id);
    }

    /**
     * Deletes the video, its topics, its views and its files.
     */
    @DeleteMapping("/api/admin/videos/{id}")
    @Transactional
    Map<String, Object> delete(@PathVariable long id, HttpServletRequest r) {
        long admin = admin(r);
        var v = video(id);
        db.update("delete from video_views where video_id=?", id);
        db.update("delete from video_skills where video_id=?", id);
        db.update("delete from videos where id=?", id);
        removeFile(v.get("file_name"));
        removeFile(v.get("subtitles_file"));
        log.info("Video {} «{}» deleted by admin {}", id, v.get("title"), admin);
        return Map.of("deleted", id);
    }

    private void removeFile(Object name) {
        Path path = stored(name);
        if (path == null) return;
        try {
            Files.deleteIfExists(path);
        } catch (IOException e) {
            log.warn("Could not delete {}: {}", path, e.toString());
        }
    }

    private String fileName(long id, String extension) {
        byte[] b = new byte[4];
        random.nextBytes(b);
        return "video-" + id + "-" + HexFormat.of().formatHex(b) + "." + extension;
    }

    /**
     * Uploads or replaces the video file: the request body is the MP4 itself (Content-Type video/mp4), copied to disk as it
     * arrives. The duration is read from the file (the moov/mvhd box); a file without it is not an MP4 and is refused.
     */
    @PutMapping("/api/admin/videos/{id}/file")
    Map<String, Object> upload(@PathVariable long id, HttpServletRequest r) throws IOException {
        long admin = admin(r);
        video(id);
        long declared = r.getContentLengthLong();
        if (declared > maxUploadBytes) throw new ApiError("VIDEO_TOO_LARGE", "Файл больше " + (maxUploadBytes >> 20) + " МБ");
        Files.createDirectories(dir);
        Path part = dir.resolve(".upload-" + id + "-" + HexFormat.of().formatHex(random.generateSeed(4)) + ".part");
        String name = fileName(id, "mp4");
        try {
            long size = copy(r.getInputStream(), part, maxUploadBytes);
            if (size == 0) throw new ApiError("INVALID_VIDEO_FILE", "Файл пустой");
            double duration = mp4Duration(part);
            if (duration <= 0) throw new ApiError("INVALID_VIDEO_FILE", "Это не MP4-видео (нет длительности в файле)");
            Files.move(part, dir.resolve(name), StandardCopyOption.ATOMIC_MOVE);
            Object old = replaceFile(id, name, size, duration);
            removeFile(old);
            log.info("Video {} file uploaded by admin {}: {} bytes, {} s", id, admin, size, Math.round(duration));
            return describe(id);
        } finally {
            Files.deleteIfExists(part);
        }
    }

    private Object replaceFile(long id, String name, long size, double duration) {
        var v = video(id);
        db.update("update videos set file_name=?, size_bytes=?, duration_seconds=?, uploaded_at=? where id=?", name, size, duration, now(), id);
        return v.get("file_name");
    }

    private static long copy(InputStream in, Path target, long limit) throws IOException {
        long total = 0;
        byte[] buffer = new byte[1 << 16];
        try (var out = Files.newOutputStream(target)) {
            for (int n; (n = in.read(buffer)) > 0; ) {
                total += n;
                if (total > limit) throw new ApiError("VIDEO_TOO_LARGE", "Файл больше " + (limit >> 20) + " МБ");
                out.write(buffer, 0, n);
            }
        }
        return total;
    }

    /**
     * Subtitles for the player: a WebVTT file (an SRT file is converted). The raw request body, at most 2 MB, UTF-8.
     */
    @PutMapping("/api/admin/videos/{id}/subtitles")
    Map<String, Object> uploadSubtitles(@PathVariable long id, HttpServletRequest r) throws IOException {
        long admin = admin(r);
        var v = video(id);
        byte[] bytes = r.getInputStream().readNBytes((int) MAX_SUBTITLES_BYTES + 1);
        if (bytes.length > MAX_SUBTITLES_BYTES) throw new ApiError("INVALID_SUBTITLES", "Файл субтитров больше 2 МБ");
        String vtt = webVtt(new String(bytes, StandardCharsets.UTF_8));
        if (vtt == null) throw new ApiError("INVALID_SUBTITLES", "Нужен файл субтитров WebVTT (.vtt) или SRT (.srt)");
        Files.createDirectories(dir);
        String name = fileName(id, "vtt");
        Files.writeString(dir.resolve(name), vtt, StandardCharsets.UTF_8);
        db.update("update videos set subtitles_file=? where id=?", name, id);
        removeFile(v.get("subtitles_file"));
        log.info("Video {} subtitles uploaded by admin {}", id, admin);
        return describe(id);
    }

    @DeleteMapping("/api/admin/videos/{id}/subtitles")
    Map<String, Object> deleteSubtitles(@PathVariable long id, HttpServletRequest r) {
        long admin = admin(r);
        var v = video(id);
        db.update("update videos set subtitles_file=null where id=?", id);
        removeFile(v.get("subtitles_file"));
        log.info("Video {} subtitles removed by admin {}", id, admin);
        return describe(id);
    }

    /**
     * The text as WebVTT: as it is when it starts with WEBVTT, SRT converted (comma → dot in the timings); null — neither.
     */
    static String webVtt(String text) {
        String t = text.replace("\uFEFF", "").replace("\r\n", "\n").replace('\r', '\n');
        if (t.startsWith("WEBVTT")) return t;
        var timing = java.util.regex.Pattern.compile("(?m)^(\\d{1,2}:\\d{2}:\\d{2}),(\\d{3}) --> (\\d{1,2}:\\d{2}:\\d{2}),(\\d{3})");
        if (!timing.matcher(t).find()) return null;
        return "WEBVTT\n\n" + timing.matcher(t.strip()).replaceAll("$1.$2 --> $3.$4") + "\n";
    }

    /**
     * Who of the video's course opened it and who watched it to the end, by group: every student with the video's
     * course started, plus anybody else who opened it.
     */
    @GetMapping("/api/admin/videos/{id}/views")
    Map<String, Object> views(@PathVariable long id, HttpServletRequest r) {
        admin(r);
        var v = video(id);
        double duration = v.get("duration_seconds") instanceof Number d ? d.doubleValue() : 0;
        var groups = new TreeMap<String, List<Map<String, Object>>>(Comparator.nullsLast(Comparator.naturalOrder()));
        for (var row : db.queryForList("""
                select u.id,u.display_name,u.login,u.group_name,w.opened_at,w.last_seen_at,w.opens,w.watched_seconds,w.max_position_seconds,w.completed_at
                from users u left join video_views w on w.user_id=u.id and w.video_id=?
                where u.role='STUDENT' and (w.user_id is not null or exists(select 1 from student_languages l where l.user_id=u.id and l.language=?))
                order by u.display_name""", id, v.get("language"))) {
            var student = new LinkedHashMap<String, Object>();
            student.put("id", row.get("id"));
            student.put("name", row.get("display_name"));
            student.put("login", row.get("login"));
            student.put("openedAt", row.get("opened_at"));
            student.put("lastSeenAt", row.get("last_seen_at"));
            student.put("opens", row.get("opens") == null ? 0 : row.get("opens"));
            student.put("watchedPercent", duration > 0 && row.get("watched_seconds") instanceof Number w ? (int) Math.min(100, Math.round(w.doubleValue() * 100 / duration)) : 0);
            student.put("completedAt", row.get("completed_at"));
            groups.computeIfAbsent((String) row.get("group_name"), k -> new ArrayList<>()).add(student);
        }
        var result = new ArrayList<Map<String, Object>>();
        groups.forEach((group, students) -> {
            var g = new LinkedHashMap<String, Object>();
            g.put("group", group);
            g.put("students", students);
            g.put("opened", students.stream().filter(s -> s.get("openedAt") != null).count());
            g.put("completed", students.stream().filter(s -> s.get("completedAt") != null).count());
            result.add(g);
        });
        return Map.of("video", describe(id), "groups", result);
    }

    // ---------------------------------------------------------------- MP4

    /**
     * The duration in seconds from the movie header (moov → mvhd: timescale and duration); 0 — not an MP4 or no header.
     */
    static double mp4Duration(Path file) throws IOException {
        try (var f = new RandomAccessFile(file.toFile(), "r")) {
            long[] moov = box(f, 0, f.length(), "moov");
            if (moov == null) return 0;
            long[] mvhd = box(f, moov[0], moov[1], "mvhd");
            if (mvhd == null) return 0;
            f.seek(mvhd[0]);
            int version = f.readUnsignedByte();
            f.skipBytes(3);
            long timescale, duration;
            if (version == 1) {
                f.skipBytes(16);
                timescale = f.readInt() & 0xffffffffL;
                duration = f.readLong();
            } else {
                f.skipBytes(8);
                timescale = f.readInt() & 0xffffffffL;
                duration = f.readInt() & 0xffffffffL;
            }
            return timescale == 0 || duration <= 0 ? 0 : (double) duration / timescale;
        } catch (java.io.EOFException e) {
            return 0;
        }
    }

    /**
     * The first box of this type among the boxes between from and to: {content start, content end}; null — none.
     */
    private static long[] box(RandomAccessFile f, long from, long to, String type) throws IOException {
        long at = from;
        while (at + 8 <= to) {
            f.seek(at);
            long size = f.readInt() & 0xffffffffL;
            byte[] name = new byte[4];
            f.readFully(name);
            long header = 8;
            if (size == 1) {
                size = f.readLong();
                header = 16;
            } else if (size == 0) size = to - at;
            if (size < header || at + size > to) return null;
            if (type.equals(new String(name, StandardCharsets.ISO_8859_1))) return new long[]{at + header, at + size};
            at += size;
        }
        return null;
    }
}
