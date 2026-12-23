package ru.teacherstaff.adaptive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Video lectures end to end: the teacher's screen (create, topics of the course only, upload with the duration read from
 * the MP4, subtitles, hide, delete), the student's offer by topic, the file with Range for seeking and only for signed-in
 * users, the place kept between openings, «watched» only when most of the video was played, the views by group, and
 * no videos while a practice attestation runs.
 */
@SpringBootTest
@AutoConfigureMockMvc
class VideoLecturesIntegrationTest {
  @Autowired MockMvc mvc; @Autowired JdbcTemplate db; @Autowired ObjectMapper json; @Autowired VideoLectures videos;
  @MockBean PistonCodeRunner runner;
  @MockBean LlmTutor tutor;
  @MockBean LearningContentGenerator generator;
  @MockBean Clock clock;
  static final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2041-03-01T10:00:00Z"));
  static Path dir;

  @DynamicPropertySource static void properties(DynamicPropertyRegistry p) throws IOException {
    dir = Files.createTempDirectory("videos-test");
    p.add("spring.datasource.url", () -> "jdbc:sqlite:file:videos-" + UUID.randomUUID() + "?mode=memory&cache=shared");
    p.add("app.diagnostic.source", () -> Path.of("..", "java_initial_diagnostic_mvp_v2.md").toAbsolutePath().toString());
    p.add("app.diagnostic.python-source", () -> Path.of("..", "python_initial_diagnostic_mvp.md").toAbsolutePath().toString());
    p.add("app.bootstrap-admin-login", () -> "admin");
    p.add("app.bootstrap-admin-password", () -> "admin-pass");
    p.add("app.task-audit.enabled", () -> "false");
    p.add("app.lesson.idle-close.enabled", () -> "false");
    p.add("app.board.auto-finish.enabled", () -> "false");
    p.add("app.video.dir", () -> dir.toString());
  }

  @BeforeEach void prepare() {
    db.update("update users set password_hash=? where login='admin'", new BCryptPasswordEncoder().encode("admin-pass"));
    when(runner.configured()).thenReturn(true);
    when(runner.status(any(Language.class))).thenReturn(new PistonCodeRunner.RuntimeStatus(true, "READY", "17.0.1"));
    when(tutor.status(anyLong())).thenReturn(new LlmStatus(false, false, false, "DISABLED", "gpt-6-luna"));
    when(clock.instant()).thenAnswer(i -> now.get());
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
  }

  @Test void teacherUploadsAndStudentWatchesWithSeekingAndStats() throws Exception {
    String admin = login("admin", "admin-pass");
    String anna = createStudent("vid-anna", "Анна", "V-1"), boris = createStudent("vid-boris", "Борис", "V-2");
    long annaId = studentId("vid-anna");
    db.update("insert or ignore into student_languages(user_id,language) values(?, 'PYTHON')", annaId);
    db.update("insert or ignore into student_languages(user_id,language) values(?, 'PYTHON')", studentId("vid-boris"));

    // Only the teacher manages videos; topics must belong to the video's course.
    expect(anna, get("/api/admin/videos"), status().isBadRequest(), "FORBIDDEN");
    expect(admin, jsonPost("/api/admin/videos", Map.of("title", "Объекты", "language", "PYTHON", "skills", List.of("CLASS_BASIC"))), status().isBadRequest(), "INVALID_VIDEO");
    expect(admin, jsonPost("/api/admin/videos", Map.of("language", "PYTHON")), status().isBadRequest(), "INVALID_VIDEO");
    var created = read(admin, jsonPost("/api/admin/videos", Map.of("title", "  Классы   и объекты ", "language", "PYTHON", "skills", List.of("PY_CLASS_BASIC", "PY_OBJECT_CREATION", "PY_CLASS_BASIC"))));
    long id = created.path("id").asLong();
    assertEquals("Классы и объекты", created.path("title").asText());
    assertEquals(List.of("PY_CLASS_BASIC", "PY_OBJECT_CREATION"), json.convertValue(created.path("skills"), List.class));
    assertFalse(created.path("uploaded").asBoolean());
    var listing = read(admin, get("/api/admin/videos"));
    JsonNode classBasic = null;
    for (var s : listing.path("skills")) if (s.path("code").asText().equals("PY_CLASS_BASIC")) classBasic = s;
    assertNotNull(classBasic);
    assertEquals(5, classBasic.path("block").asInt());
    assertTrue(classBasic.path("number").asInt() > 1, "topics are numbered within the course");

    // Not uploaded yet: nothing offered. A file that is not an MP4 is refused and leaves nothing behind.
    assertEquals(0, read(anna, get("/api/videos?skill=PY_CLASS_BASIC")).path("videos").size());
    expect(admin, put("/api/admin/videos/" + id + "/file").contentType("video/mp4").content("not a video".getBytes()), status().isBadRequest(), "INVALID_VIDEO_FILE");
    expect(anna, put("/api/admin/videos/" + id + "/file").contentType("video/mp4").content(mp4(100, 0)), status().isBadRequest(), "FORBIDDEN");
    assertEquals(0, files().size(), files().toString());

    byte[] first = mp4(100, 0);
    var uploaded = read(admin, put("/api/admin/videos/" + id + "/file").contentType("video/mp4").content(first));
    assertTrue(uploaded.path("uploaded").asBoolean());
    assertEquals(100.0, uploaded.path("durationSeconds").asDouble(), 0.01);
    assertEquals(first.length, uploaded.path("sizeBytes").asLong());

    // The student is offered it on its topics only.
    var offer = read(anna, get("/api/videos?skill=PY_OBJECT_CREATION")).path("videos");
    assertEquals(1, offer.size());
    assertEquals(id, offer.get(0).path("id").asLong());
    assertEquals(0, offer.get(0).path("position").asDouble());
    assertEquals(0, read(anna, get("/api/videos?skill=PY_FOR_RANGE")).path("videos").size());

    // The file: whole, a byte range (seeking), and nothing without a session.
    var whole = mvc.perform(get("/api/videos/" + id + "/file").cookie(cookie(anna))).andExpect(status().isOk())
        .andExpect(header().string("Accept-Ranges", "bytes")).andReturn().getResponse();
    assertArrayEquals(first, whole.getContentAsByteArray());
    var part = mvc.perform(get("/api/videos/" + id + "/file").cookie(cookie(anna)).header("Range", "bytes=8-17")).andExpect(status().isPartialContent())
        .andExpect(header().string("Content-Range", "bytes 8-17/" + first.length)).andReturn().getResponse();
    assertArrayEquals(Arrays.copyOfRange(first, 8, 18), part.getContentAsByteArray());
    mvc.perform(get("/api/videos/" + id + "/file")).andExpect(status().isUnauthorized());

    // The place is kept; seeking to the end without playing is not «watched».
    progress(anna, id, Map.of("position", 0, "played", 0, "opened", true));
    now.set(now.get().plusSeconds(30));
    assertFalse(progress(anna, id, Map.of("position", 30, "played", 30)).path("completed").asBoolean());
    now.set(now.get().plusSeconds(5));
    var skipped = progress(anna, id, Map.of("position", 100, "played", 500, "ended", true));
    assertFalse(skipped.path("completed").asBoolean(), "played time is capped by the wall time; 30+20 s of 100 is not watched");
    assertEquals(0, skipped.path("position").asDouble(), "after the end the next opening starts from the beginning");
    now.set(now.get().plusSeconds(10));
    progress(anna, id, Map.of("position", 40, "played", 0, "opened", true));
    assertEquals(40, read(anna, get("/api/videos?skill=PY_CLASS_BASIC")).path("videos").get(0).path("position").asDouble(), 0.01);
    now.set(now.get().plusSeconds(60));
    var done = progress(anna, id, Map.of("position", 100, "played", 60, "ended", true));
    assertTrue(done.path("completed").asBoolean());
    assertTrue(read(anna, get("/api/videos?skill=PY_CLASS_BASIC")).path("videos").get(0).path("completed").asBoolean());

    // Teacher's views: by group, everyone of the course listed, opened / watched counted.
    var views = read(admin, get("/api/admin/videos/" + id + "/views"));
    assertEquals(1, views.path("video").path("opened").asInt());
    assertEquals(1, views.path("video").path("completed").asInt());
    var groups = new HashMap<String, JsonNode>();
    for (var g : views.path("groups")) groups.put(g.path("group").asText(), g);
    assertEquals(1, groups.get("V-1").path("completed").asInt());
    assertEquals(2, groups.get("V-1").path("students").get(0).path("opens").asInt());
    assertEquals(0, groups.get("V-2").path("opened").asInt());
    assertEquals("Борис", groups.get("V-2").path("students").get(0).path("name").asText());
    expect(boris, get("/api/admin/videos/" + id + "/views"), status().isBadRequest(), "FORBIDDEN");

    // Subtitles: SRT becomes WebVTT; anything else is refused.
    expect(admin, put("/api/admin/videos/" + id + "/subtitles").contentType("text/plain").content("hello"), status().isBadRequest(), "INVALID_SUBTITLES");
    read(admin, put("/api/admin/videos/" + id + "/subtitles").contentType("text/plain").content("1\r\n00:00:01,000 --> 00:00:02,500\r\nПривет\r\n".getBytes(StandardCharsets.UTF_8)));
    String vtt = mvc.perform(get("/api/videos/" + id + "/subtitles").cookie(cookie(anna))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    assertTrue(vtt.startsWith("WEBVTT") && vtt.contains("00:00:01.000 --> 00:00:02.500") && vtt.contains("Привет"), vtt);

    // Replacing the file removes the old one; hiding takes the video from students, not from the teacher.
    var replaced = read(admin, put("/api/admin/videos/" + id + "/file").contentType("video/mp4").content(mp4(250, 1)));
    assertEquals(250.0, replaced.path("durationSeconds").asDouble(), 0.01);
    assertEquals(2, files().size(), "one video and its subtitles: " + files());
    read(admin, patch("/api/admin/videos/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"active\":false}"));
    assertEquals(0, read(anna, get("/api/videos?skill=PY_CLASS_BASIC")).path("videos").size());
    mvc.perform(get("/api/videos/" + id + "/file").cookie(cookie(anna))).andExpect(status().isNotFound());
    mvc.perform(get("/api/videos/" + id + "/file").cookie(cookie(admin))).andExpect(status().isOk());
    read(admin, patch("/api/admin/videos/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"active\":true,\"skills\":[\"PY_INIT_METHOD\"]}"));
    assertEquals(1, read(anna, get("/api/videos?skill=PY_INIT_METHOD")).path("videos").size());
    assertEquals(0, read(anna, get("/api/videos?skill=PY_CLASS_BASIC")).path("videos").size());

    // A running practice attestation: no videos offered, the file is closed.
    long lesson = db.queryForObject("insert into lessons(user_id,lesson_number,language) values(?,1,'PYTHON') returning id", Long.class, annaId);
    long practice = db.queryForObject("insert into topic_retakes(user_id,skill_code,lesson_id,started_at,kind) values(?,'PY_INIT_METHOD',?,?,'ATTESTATION') returning id", Long.class, annaId, lesson, now.get().toString());
    var busy = read(anna, get("/api/videos?skill=PY_INIT_METHOD"));
    assertEquals(0, busy.path("videos").size());
    assertEquals("PRACTICE_RUNNING", busy.path("reason").asText());
    expect(anna, get("/api/videos/" + id + "/file"), status().isBadRequest(), "PRACTICE_RUNNING");
    db.update("update topic_retakes set finished_at=? where id=?", now.get().toString(), practice);
    assertEquals(1, read(anna, get("/api/videos?skill=PY_INIT_METHOD")).path("videos").size());

    // Deleting removes the row, its views and its files.
    read(admin, delete("/api/admin/videos/" + id));
    assertEquals(0, files().size(), files().toString());
    assertEquals(0, (int) db.queryForObject("select count(*) from video_views where video_id=?", Integer.class, id));
    mvc.perform(get("/api/videos/" + id + "/file").cookie(cookie(anna))).andExpect(status().isNotFound());
  }

  @Test void durationIsReadFromBothHeaderVersionsAndTheFolderDefaultsBesideTheDatabase() throws Exception {
    Path f = Files.createTempFile("mvhd", ".mp4");
    Files.write(f, mp4(437.333, 1));
    assertEquals(437.333, VideoLectures.mp4Duration(f), 0.001);
    Files.write(f, mp4(12.5, 0));
    assertEquals(12.5, VideoLectures.mp4Duration(f), 0.001);
    Files.write(f, "ftypjunk".getBytes());
    assertEquals(0, VideoLectures.mp4Duration(f));
    Files.delete(f);
    assertEquals(Path.of("/app/data/videos"), VideoLectures.videoDir("", "jdbc:sqlite:/app/data/adaptive-tutor.db"));
    assertEquals(Path.of("/srv/v"), VideoLectures.videoDir("/srv/v", "jdbc:sqlite:/app/data/adaptive-tutor.db"));
    assertFalse(VideoLectures.completed(100, 100, 69));
    assertTrue(VideoLectures.completed(100, 97.5, 70));
  }

  /** A minimal MP4: ftyp, an mdat with some bytes, then moov with an mvhd of this version (timescale 1000). */
  static byte[] mp4(double seconds, int version) throws IOException {
    var out = new ByteArrayOutputStream();
    var d = new DataOutputStream(out);
    d.writeInt(16); d.writeBytes("ftyp"); d.writeBytes("isom"); d.writeInt(512);
    d.writeInt(8 + 32); d.writeBytes("mdat"); d.write(new byte[32]);
    long duration = Math.round(seconds * 1000);
    int mvhd = version == 1 ? 8 + 4 + 16 + 4 + 8 + 80 : 8 + 4 + 8 + 4 + 4 + 80;
    d.writeInt(8 + mvhd); d.writeBytes("moov");
    d.writeInt(mvhd); d.writeBytes("mvhd"); d.writeByte(version); d.write(new byte[3]);
    if (version == 1) { d.writeLong(0); d.writeLong(0); d.writeInt(1000); d.writeLong(duration); }
    else { d.writeInt(0); d.writeInt(0); d.writeInt(1000); d.writeInt((int) duration); }
    d.write(new byte[80]);
    return out.toByteArray();
  }

  private List<Path> files() throws IOException {
    try (var s = Files.list(dir)) { return s.toList(); }
  }
  private JsonNode progress(String token, long id, Map<String, Object> body) throws Exception {
    return read(token, jsonPost("/api/videos/" + id + "/progress", body));
  }
  private MockHttpServletRequestBuilder jsonPost(String path, Object body) throws Exception {
    return post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
  }
  private JsonNode read(String token, MockHttpServletRequestBuilder request) throws Exception {
    return json.readTree(mvc.perform(request.cookie(cookie(token))).andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
  }
  private void expect(String token, MockHttpServletRequestBuilder request, ResultMatcher status, String error) throws Exception {
    var body = json.readTree(mvc.perform(request.cookie(cookie(token))).andExpect(status).andReturn().getResponse().getContentAsString());
    assertEquals(error, body.path("error").asText(), body.toString());
  }
  private String createStudent(String login, String name, String group) throws Exception {
    var body = new LinkedHashMap<String, Object>(Map.of("login", login, "password", "student-pass", "displayName", name, "group", group));
    mvc.perform(post("/api/admin/students").cookie(cookie(login("admin", "admin-pass"))).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).andExpect(status().isOk());
    return login(login, "student-pass");
  }
  private String login(String login, String password) throws Exception {
    return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("login", login, "password", password)))).andExpect(status().isOk()).andReturn().getResponse().getCookie("adaptive_session").getValue();
  }
  private long studentId(String login) { return db.queryForObject("select id from users where login=?", Long.class, login); }
  private jakarta.servlet.http.Cookie cookie(String value) { return new jakarta.servlet.http.Cookie("adaptive_session", value); }
}
