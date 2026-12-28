package ru.teacherstaff.adaptive;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import java.nio.file.Path;
import java.time.*;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * «К доске» end to end: the kinds chosen at the call and the test time, the choice of the items (parsons, fix, code),
 * the call (only the called student, expiry, cancel, recall, extend), the timer (autosave window, the server's finish
 * with the last autosave), the checks per item (nothing credited), the weighted grade, the pace cap, the LLM assessment
 * (verdicts, questions, unavailable), the teacher's grade, what the student may see, the rotation suggestion, the journal
 * and admin-only access. The LLM and Piston are stubbed; the clock is the test's. Every test uses topics and students of
 * its own.
 */
@SpringBootTest
@AutoConfigureMockMvc
class BoardTestsIntegrationTest {
  @Autowired MockMvc mvc; @Autowired JdbcTemplate db; @Autowired ObjectMapper json; @Autowired BoardTests board;
  @MockBean PistonCodeRunner runner;
  @MockBean LlmTutor tutor;
  @MockBean LearningContentGenerator generator;
  @MockBean Clock clock;
  /** The real analytics; a test may run a hook inside the start (between reading the call and starting it). */
  @SpyBean ProgressAnalytics analytics;
  volatile Runnable duringStart;
  static final Instant START = Instant.parse("2041-03-01T10:00:00Z");
  volatile Instant now = START;
  int order = 0;

  /** The parsons task of the tests: the block (4 meaningful lines, a comment and a blank line dropped) replaces the placeholder. */
  static final String PARSONS_STARTER = "public class Solution {\n    public static void main(String[] args) {\n        // Напиши решение здесь\n    }\n}\n";
  static final List<String> BLOCK = List.of("        int x = 1;", "        int y = 2;", "        System.out.println(x + y);", "        System.out.println(\"done\");");
  static final String BEFORE = "public class Solution {\n    public static void main(String[] args) {", AFTER = "    }\n}\n";
  static final String PARSONS_REFERENCE = BEFORE + "\n" + BLOCK.get(0) + "\n        // the second number\n" + BLOCK.get(1) + "\n\n" + BLOCK.get(2) + "\n" + BLOCK.get(3) + "\n" + AFTER;
  /** The extra line: a wrong solution replaces exactly the second line of the block. */
  static final String EXTRA = "        int y = 3;";
  /** The programs the stubbed checks accept: the reference order and the declarations swapped. */
  static final Set<String> VALID = Set.of(assembled(BLOCK), assembled(List.of(BLOCK.get(1), BLOCK.get(0), BLOCK.get(2), BLOCK.get(3))));
  static String assembled(List<String> lines) { return BEFORE + "\n" + String.join("\n", lines) + "\n" + AFTER; }
  static final String FIX_REFERENCE = "int a = 1;\nint b = 2;\nint c = 3;\nprint(a + b + c);\n";

  @org.junit.jupiter.api.io.TempDir static Path databaseDir;

  @DynamicPropertySource static void properties(DynamicPropertyRegistry p) {
    p.add("spring.datasource.url", () -> "jdbc:sqlite:" + databaseDir.resolve("board.db"));
    p.add("app.diagnostic.source", () -> Path.of("..", "java_initial_diagnostic_mvp_v2.md").toAbsolutePath().toString());
    p.add("app.bootstrap-admin-login", () -> "admin");
    p.add("app.bootstrap-admin-password", () -> "admin-pass");
    p.add("app.task-audit.enabled", () -> "false");
    p.add("app.lesson.idle-close.enabled", () -> "false");
    p.add("app.board.auto-finish.enabled", () -> "false"); // the tests drive finishing through requests
  }
  @BeforeEach void prepare() {
    db.update("update users set password_hash=? where login='admin'", new BCryptPasswordEncoder().encode("admin-pass"));
    db.update("delete from app_settings where key='session_date'");
    // Most tests start from the student's own account; the station tests switch it off.
    db.update("insert into app_settings(key,value) values('board_student_start','true') on conflict(key) do update set value=excluded.value");
    now = START;
    when(clock.instant()).thenAnswer(i -> now);
    when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    when(runner.configured()).thenReturn(true);
    when(runner.status(any(Language.class))).thenReturn(new PistonCodeRunner.RuntimeStatus(true, "READY", "17.0.1"));
    when(runner.run(any(Language.class), anyString(), anyString())).thenAnswer(call -> ((String) call.getArgument(1)).contains("RIGHT") || VALID.contains((String) call.getArgument(1))
        ? new PistonCodeRunner.Run(true, "Решение прошло скрытые проверки", PistonCodeRunner.Outcome.PASSED)
        : new PistonCodeRunner.Run(false, "Неверный вывод программы", PistonCodeRunner.Outcome.CHECK_FAILED));
    when(runner.console(any(Language.class), anyString())).thenReturn(new PistonCodeRunner.Console("OK", "printed\n", null, false));
    when(runner.console(any(Language.class), anyString(), anyString())).thenReturn(new PistonCodeRunner.Console("OK", "printed\n", null, false));
    when(tutor.status(anyLong())).thenReturn(new LlmStatus(false, false, false, "DISABLED", "gpt-6-luna"));
    when(generator.available()).thenReturn(false);
    board.runBackgroundWorkWith(Runnable::run);
    duringStart = null;
    doAnswer(call -> { var hook = duringStart; duringStart = null; if (hook != null) hook.run(); return call.callRealMethod(); }).when(analytics).studentSession(anyLong(), any(), any());
  }

  // ---------------------------------------------------------------- kinds and time

  @Test void aTeacherFindsAndCallsAnArchivedHardTask() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("bank-hard", "Студент", "BANK"); long student = studentId("bank-hard");
    String topic = skill("BT_BANK_HARD", 2);
    long task = codeTask(topic, 2, "CURATED", "curated:bank-hard:1");
    db.update("update tasks set title='Редкая задача циклы',mode='HARD',active=0,reference_code='SECRET REFERENCE' where id=?", task);
    db.update("insert into task_cases(task_id,ordinal,input,expected,is_public) values(?,1,'42\n','ok\n',1)", task);
    var search = read(admin, get("/api/admin/board/bank").param("language", "JAVA").param("query", "ЦИКЛЫ"));
    assertTrue(search.path("tasks").toString().contains("Редкая задача циклы"));
    expect(token, get("/api/admin/board/bank").param("language", "JAVA"), status().isBadRequest(), "FORBIDDEN");
    long id = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + student + ",\"language\":\"JAVA\",\"taskId\":" + task + "}")).path("id").asLong();
    expect(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"fix\"]}"), status().isBadRequest(), "BOARD_FIXED_TASK");
    var started = read(token, post("/api/board/tests/{id}/start", id));
    assertEquals("Редкая задача циклы", started.path("items").get(0).path("title").asText());
    assertTrue(started.path("items").get(0).path("bankTask").asBoolean());
    assertFalse(started.toString().contains("SECRET REFERENCE"));
    assertEquals(task, adminTest(admin, id).path("items").get(0).path("taskId").asLong());
    read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"print(1)\",\"stdin\":\"42\"}"));
    verify(runner).console(Language.JAVA, "print(1)", "42");
    expect(admin, post("/api/admin/board/tests/{id}/items/code/replace", id), status().isBadRequest(), "BOARD_FIXED_TASK");
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\"}"));
    verify(runner).run(eq(Language.JAVA), eq("RIGHT"), contains("42"));
    long again = read(admin, post("/api/admin/board/tests/{id}/recall", id)).path("id").asLong();
    String stationToken = stationToken(admin);
    var stationView = station(stationToken, post("/api/station/tests/{id}/start", again));
    assertFalse(stationView.toString().contains("SECRET REFERENCE"));
    assertEquals(task, adminTest(admin, again).path("items").get(0).path("taskId").asLong());
    // Autosave and teacher pause may both arrive while the station's console run is in flight.
    when(runner.console(Language.JAVA, "station code", "123")).thenAnswer(invocation -> {
      station(stationToken, put("/api/station/tests/{id}/answers", again).contentType(MediaType.APPLICATION_JSON)
          .content("{\"code\":\"newer draft\"}"));
      read(admin, post("/api/admin/board/tests/{id}/pause", again));
      return new PistonCodeRunner.Console("OK", "printed", null, false);
    });
    station(stationToken, post("/api/station/tests/{id}/run", again).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"station code\",\"stdin\":\"123\"}"));
    verify(runner).console(Language.JAVA, "station code", "123");
    var paused = station(stationToken, get("/api/station/current")).path("test");
    assertTrue(paused.path("pausedAt").isTextual());
    assertEquals("newer draft", paused.path("answers").path("code").asText());
    finishNow(admin, again);
    mvc.perform(delete("/api/station").header("X-Board-Station", stationToken)).andExpect(status().isNoContent());
  }

  /** The language is the student's own, kept in the profile: the shared board PC gives his items in it, whatever its browser asks for. */
  @Test void theBoardSpeaksTheLanguageOfTheStudentsProfile() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("lang-fr", "Пьер", "LANG"); long student = studentId("lang-fr");
    String topic = skill("BT_LANG", 2);
    long task = codeTask(topic, 2, "CURATED", "curated:lang:1");
    expect(token, patch("/api/me/locale").contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"en\"}"), status().isBadRequest(), "LOCALE_UNKNOWN");
    assertEquals("fr", read(token, patch("/api/me/locale").contentType(MediaType.APPLICATION_JSON).content("{\"locale\":\"fr\"}")).path("uiLocale").asText());
    assertEquals("fr", db.queryForObject("select ui_locale from users where id=?", String.class, student));
    long id = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + student + ",\"language\":\"JAVA\",\"taskId\":" + task + "}")).path("id").asLong();
    String stationToken = stationToken(admin);
    assertEquals("fr", station(stationToken, post("/api/station/tests/{id}/start", id).header("Accept-Language", "ru")).path("contentLocale").asText());
    assertEquals("fr", station(stationToken, get("/api/station/current").header("Accept-Language", "ru")).path("test").path("contentLocale").asText());
    finishNow(admin, id);
    mvc.perform(delete("/api/station").header("X-Board-Station", stationToken)).andExpect(status().isNoContent());
  }

  @Test void theKindsAreChosenAtTheCallAndGiveTheTime() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("kd-a", "Карина", "K-1"); long a = studentId("kd-a");
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("userId", a, "language", "JAVA", "planDate", "2041-01-01"))), status().isBadRequest(), "INVALID_DATE");
    simpleBank(a, "BT_KD");
    var all = call(admin, a, null);
    assertEquals(List.of("parsons", "fix", "code"), texts(all.path("kinds")), "no kinds: all three"); assertEquals(420, all.path("durationSeconds").asInt(), "2 + 2 + 3 minutes");
    var current = read(token, get("/api/board/current")).path("call");
    assertEquals(List.of("parsons", "fix", "code"), texts(current.path("kinds"))); assertEquals(420, current.path("durationSeconds").asInt());
    var two = call(admin, a, List.of("code", "parsons", "code"));
    assertEquals(List.of("parsons", "code"), texts(two.path("kinds")), "stored in the canonical order"); assertEquals(300, two.path("durationSeconds").asInt());
    for (var bad : List.of("[]", "[\"output\"]", "\"code\"", "[\"code\",7]"))
      expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + a + ",\"language\":\"JAVA\",\"kinds\":" + bad + "}"), status().isBadRequest(), "INVALID_KINDS");
    // The recall keeps the kinds; the test lasts their minutes and has their items only.
    var recalled = read(admin, post("/api/admin/board/tests/{id}/recall", two.path("id").asLong()));
    assertEquals(List.of("parsons", "code"), texts(recalled.path("kinds"))); assertEquals(300, recalled.path("durationSeconds").asInt());
    var test = read(token, post("/api/board/tests/{id}/start", recalled.path("id").asLong()));
    assertEquals(START.plusSeconds(300).toString(), test.path("endsAt").asText()); assertEquals(300, test.path("durationSeconds").asInt());
    assertEquals(List.of("parsons", "code"), test.path("items").findValuesAsText("kind"));
    assertEquals(Set.of("parsons", "code"), fields(test.path("answers"))); assertEquals(0, test.path("answers").path("parsons").size());
    finishNow(admin, test.path("id").asLong());
    var fix = read(token, post("/api/board/tests/{id}/start", call(admin, a, List.of("fix")).path("id").asLong()));
    assertEquals(START.plusSeconds(120).toString(), fix.path("endsAt").asText());
    assertEquals(List.of("fix"), fix.path("items").findValuesAsText("kind"));
  }

  // ---------------------------------------------------------------- items

  @Test void theCodeItemComesFromTheFarthestTopicPreferringABankTaskOfMediumDifficultyAndSize() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("it-a", "Ирина", "B-1"); long a = studentId("it-a");
    String nearer = skill("BT_IT_NEAR", 2), farthest = skill("BT_IT_FAR", 2);
    passed(a, farthest, START.minus(Duration.ofDays(40)));
    passed(a, nearer, START.minus(Duration.ofDays(3)));
    // The farthest topic: a solved story, an unsolved one (two variants, 5 lines), a trivial one, a long one, an easier one,
    // a generated one, an input task, a hard task.
    String five = "x();\n".repeat(5);
    long solved = codeTask(farthest, 2, "CURATED", "curated:it-solved:1"); codeTask(farthest, 2, "CURATED", "curated:it-solved:2"); credit(a, solved);
    long wanted1 = codeTask(farthest, 2, "CURATED", "curated:it-fresh:1"), wanted2 = codeTask(farthest, 2, "CURATED", "curated:it-fresh:2");
    for (long t : List.of(solved, wanted1, wanted2)) db.update("update tasks set reference_code=? where id=?", "starter " + t + "\n" + five, t);
    long trivial = codeTask(farthest, 2, "CURATED", "curated:it-trivial:1"); db.update("update tasks set reference_code=? where id=?", "starter " + trivial + "\nx();\n", trivial);
    long longer = codeTask(farthest, 2, "CURATED", "curated:it-long:1"); db.update("update tasks set reference_code=? where id=?", "starter " + longer + "\n" + "x();\n".repeat(11), longer);
    codeTask(farthest, 1, "CURATED", "curated:it-easier:1"); codeTask(farthest, 2, "LLM", null);
    long io = codeTask(farthest, 2, "CURATED", "curated:it-io:1"); db.update("update tasks set goal_json='{\"kind\":\"IO_BEHAVIOR\"}' where id=?", io);
    long hard = codeTask(farthest, 2, "CURATED", "curated:it-hard:1"); db.update("update tasks set mode='HARD' where id=?", hard);
    codeTask(nearer, 2, "CURATED", "curated:it-nearer:1");

    for (int i = 0; i < 6; i++) {
      var test = startTest(admin, token, a, List.of("code"));
      var code = test.path("items").get(0);
      var item = adminTest(admin, test.path("id").asLong()).path("items").get(0);
      long codeTask = item.path("taskId").asLong();
      assertTrue(Set.of(wanted1, wanted2).contains(codeTask), "an unsolved curated story of the farthest topic at difficulty 2, neither trivial nor long, got " + codeTask);
      assertEquals(farthest, item.path("skillCode").asText()); assertEquals(2, item.path("difficulty").asInt()); assertEquals("above", item.path("zone").asText(), "no plan: everything is above the minimum");
      assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "starterCode"), fields(code));
      assertEquals("code", code.path("kind").asText()); assertEquals("JAVA", code.path("language").asText()); assertEquals("Задача " + codeTask, code.path("title").asText());
      assertEquals("starter " + codeTask, code.path("starterCode").asText()); assertEquals("starter " + codeTask, test.path("answers").path("code").asText());
      finishNow(admin, test.path("id").asLong());
    }
    assertEquals(0, count("select count(*) from submissions where task_id in (?,?)", wanted1, wanted2), "a board test makes no submissions");
    // Only a generated task in the farthest topic: a bank task of a nearer topic first.
    db.update("update tasks set active=0 where skill_code=? and source='CURATED'", farthest);
    long nearerTask = db.queryForObject("select id from tasks where external_key='curated:it-nearer:1'", Long.class);
    assertEquals(nearerTask, adminTest(admin, startTest(admin, token, a, List.of("code")).path("id").asLong()).path("items").get(0).path("taskId").asLong());
  }

  @Test void withoutPracticeTheDiagnosticThenTheFirstTopic() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("fb-a", "Фёдор", "B-3"); long a = studentId("fb-a");
    String confirmed = skill("BT_FB_CONF", 3);
    confirm(a, confirmed);
    long code = codeTask(confirmed, 2, "CURATED", "curated:fb-code:1"), parsons = parsonsTask(confirmed, 3, "curated:fb-parsons:1", true);
    var view = adminTest(admin, startTest(admin, token, a, List.of("parsons", "code")).path("id").asLong());
    assertEquals(parsons, view.path("items").get(0).path("taskId").asLong(), "a topic confirmed by the diagnostic counts as reached");
    assertEquals(code, view.path("items").get(1).path("taskId").asLong());

    String first = db.queryForObject("select code from skills where language='JAVA' order by block_no,sort_order,code limit 1", String.class);
    String token2 = createStudent("fb-b", "Фаина", "B-3"); long b = studentId("fb-b");
    codeTask(first, 2, "CURATED", "curated:fb-first:1"); parsonsTask(first, 3, "curated:fb-first-p:1", false);
    var second = adminTest(admin, startTest(admin, token2, b, List.of("parsons", "code")).path("id").asLong());
    assertEquals(first, second.path("items").get(0).path("skillCode").asText(), "nothing passed: the course's first topic");
    assertEquals(first, second.path("items").get(1).path("skillCode").asText());
    // The first topic has no task for «Исправь ошибку»: never a topic beyond the range, the error names the kind.
    String later = skill("BT_FB_LATER", 9);
    fixTask(later, 2, "curated:fb-later-fix:1", Map.of("b равно 3", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n"));
    String token3 = createStudent("fb-c", "Фатима", "B-3"); long c = studentId("fb-c");
    var refused = json.readTree(mvc.perform(post("/api/board/tests/{id}/start", call(admin, c, List.of("fix")).path("id").asLong()).cookie(cookie(token3)))
        .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
    assertEquals("NO_BOARD_TASK", refused.path("error").asText(), "nothing to fix in the first topic, a later topic is not reached");
    // No task of a kind in the whole course: the error names it.
    var body = json.readTree(mvc.perform(post("/api/board/tests/{id}/start", read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON)
            .content(json.writeValueAsString(Map.of("userId", b, "language", "PYTHON", "kinds", List.of("fix"))))).path("id").asLong()).cookie(cookie(token2)))
        .andExpect(status().isBadRequest()).andReturn().getResponse().getContentAsString());
    assertEquals("NO_BOARD_TASK", body.path("error").asText()); assertTrue(body.path("message").asText().contains("Исправь ошибку"), body.toString());
  }

  @Test void aHardModeStudentGetsTheSameKindOfTest() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("hm-a", "Хасан", "B-4"); long a = studentId("hm-a");
    String topic = skill("BT_HM", 2);
    passed(a, topic, START.minus(Duration.ofDays(2)));
    db.update("update users set hard_mode_allowed=1,hard_mode_on=1 where id=?", a);
    long hard = codeTask(topic, 1, "CURATED", "curated:hm-hard:1"); db.update("update tasks set mode='HARD' where id=?", hard);
    long regular = codeTask(topic, 3, "CURATED", "curated:hm-regular:1");
    var view = adminTest(admin, startTest(admin, token, a, List.of("code")).path("id").asLong());
    assertEquals(regular, view.path("items").get(0).path("taskId").asLong(), "a regular task, never a hard one");
  }

  @Test void theParsonsItemFromAnOlderTopicWithItsLinesShuffledAndNothingLeaked() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("ps-a", "Патимат", "P-1"); long a = studentId("ps-a");
    String older = skill("BT_PS_OLD", 2), recent = skill("BT_PS_NEW", 2);
    passed(a, older, START.minus(Duration.ofDays(30))); passed(a, recent, START.minus(Duration.ofDays(2)));
    parsonsTask(recent, 2, "curated:ps-recent:1", true); // a recent topic: only when no older one has a task
    // Not eligible: two placeholders; a block of three lines; the reference does not keep the starter.
    long two = parsonsTask(older, 2, "curated:ps-two:1", true); db.update("update tasks set starter_code=? where id=?", PARSONS_STARTER.replace("    }\n}", "        // Напиши решение здесь\n    }\n}"), two);
    long three = parsonsTask(older, 2, "curated:ps-three:1", true); db.update("update tasks set reference_code=replace(reference_code,?,'') where id=?", BLOCK.get(3) + "\n", three);
    long other = parsonsTask(older, 2, "curated:ps-other:1", true); db.update("update tasks set reference_code=replace(reference_code,'public class','class') where id=?", other);
    long plain = parsonsTask(older, 2, "curated:ps-plain:1", false), withExtra = parsonsTask(older, 2, "curated:ps-extra:1", true);
    var orders = new HashSet<List<String>>();
    for (int i = 0; i < 5; i++) {
      var test = startTest(admin, token, a, List.of("parsons")); long id = test.path("id").asLong();
      var item = adminTest(admin, id).path("items").get(0);
      assertEquals(withExtra, item.path("taskId").asLong(), "an eligible task of the older topic, the one with an extra line preferred");
      assertEquals(BEFORE, item.path("before").asText()); assertEquals(AFTER, item.path("after").asText());
      assertEquals(5, item.path("lines").size()); assertEquals(List.of("l1", "l2", "l3", "l4", "l5"), item.path("lines").findValuesAsText("id"), "numbered in the order shown");
      var text = new HashMap<String, String>(); for (var l : item.path("lines")) text.put(l.path("id").asText(), l.path("text").asText());
      assertEquals(BLOCK, texts(item.path("solution")).stream().map(text::get).toList(), "the solution: the block in the reference order, with its indentation");
      assertEquals(EXTRA, text.get(item.path("extraLineId").asText()));
      var shown = item.path("lines").findValuesAsText("text").stream().filter(BLOCK::contains).toList();
      assertNotEquals(BLOCK, shown, "never in the solution order"); orders.add(item.path("lines").findValuesAsText("text"));
      assertEquals(PARSONS_REFERENCE, item.path("reference").asText());
      // The student: the lines and their number, nothing of the solution.
      var p = test.path("items").get(0);
      assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "before", "after", "lines", "extraLines"), fields(p));
      assertEquals(1, p.path("extraLines").asInt()); assertEquals(item.path("lines"), p.path("lines")); assertEquals(Set.of("id", "text"), fields(p.path("lines").get(0)));
      String body = mvc.perform(get("/api/board/current").cookie(cookie(token))).andReturn().getResponse().getContentAsString();
      for (String leak : List.of("solution", "extraLineId", "reference", "the second number", "taskId", "externalKey", "wrong"))
        assertFalse(body.contains(leak), "the student view leaks " + leak);
      finishNow(admin, id);
    }
    assertTrue(orders.size() > 1, "shuffled at random");
    // Without the extra line: no extra line; a test of another student without the preferred task.
    db.update("update tasks set active=0 where id=?", withExtra);
    var item = adminTest(admin, startTest(admin, token, a, List.of("parsons")).path("id").asLong()).path("items").get(0);
    assertEquals(plain, item.path("taskId").asLong()); assertEquals(0, item.path("extraLines").asInt()); assertTrue(item.path("extraLineId").isNull()); assertEquals(4, item.path("lines").size());
    assertTrue(two > 0 && three > 0 && other > 0);
  }

  @Test void parsonsIsAssembledAndCheckedAnyRightOrderPassesAndTheAnswersAreValidated() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("pa-a", "Пётр", "P-2"); long a = studentId("pa-a");
    String older = skill("BT_PA_OLD", 2); passed(a, older, START.minus(Duration.ofDays(30)));
    parsonsTask(older, 2, "curated:pa:1", true);
    // Another valid order (the declarations swapped) passes.
    long id = startTest(admin, token, a, List.of("parsons")).path("id").asLong();
    var ids = idsOf(adminTest(admin, id).path("items").get(0));
    var swapped = List.of(ids.get(BLOCK.get(1)), ids.get(BLOCK.get(0)), ids.get(BLOCK.get(2)), ids.get(BLOCK.get(3)));
    for (var bad : List.of("{\"parsons\":[\"l1\",\"l9\"]}", "{\"parsons\":[\"l1\",\"l1\"]}", "{\"parsons\":\"l1\"}", "{\"code\":\"RIGHT\"}", "{\"fix\":\"x\"}"))
      expect(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content(bad), status().isBadRequest(), "INVALID_ANSWER");
    expect(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"parsons\",\"code\":\"x\"}"), status().isBadRequest(), "INVALID_ITEM");
    expect(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"), status().isBadRequest(), "INVALID_ITEM");
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("parsons", swapped.subList(0, 2)))));
    assertEquals(swapped.subList(0, 2), texts(read(token, get("/api/board/current")).path("test").path("answers").path("parsons")), "autosaved");
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("parsons", swapped))));
    var view = adminTest(admin, id); var result = view.path("results").get(0);
    assertEquals(swapped, texts(view.path("answers").path("parsons")));
    assertEquals(Set.of("kind", "itemKey", "passed", "output", "outcome", "console", "unavailable", "program"), fields(result));
    assertTrue(result.path("passed").asBoolean()); assertEquals(assembled(List.of(BLOCK.get(1), BLOCK.get(0), BLOCK.get(2), BLOCK.get(3))), result.path("program").asText());
    assertEquals("5", view.path("ruleGrade").asText());

    // The extra line instead of its twin: the checks fail.
    id = startTest(admin, token, a, List.of("parsons")).path("id").asLong();
    var item = adminTest(admin, id).path("items").get(0); ids = idsOf(item);
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(Map.of("parsons", List.of(ids.get(BLOCK.get(0)), item.path("extraLineId").asText(), ids.get(BLOCK.get(2)), ids.get(BLOCK.get(3)))))));
    result = adminTest(admin, id).path("results").get(0);
    assertFalse(result.path("passed").asBoolean()); assertTrue(result.path("program").asText().contains(EXTRA)); assertEquals("Неверный вывод программы", result.path("output").asText());
    // Nothing placed: not passed, nothing run.
    id = startTest(admin, token, a, List.of("parsons")).path("id").asLong();
    clearInvocations(runner);
    finishNow(admin, id);
    view = adminTest(admin, id); result = view.path("results").get(0);
    assertFalse(result.path("passed").asBoolean()); assertEquals("Программа не собрана", result.path("output").asText()); assertTrue(result.path("program").isNull());
    assertEquals("2", view.path("ruleGrade").asText());
    verify(runner, never()).run(any(Language.class), anyString(), anyString());
  }

  @Test void theFixItemShowsTheSmallestBugAndIsCheckedLikeCode() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("fx-a", "Фатима", "F-1"); long a = studentId("fx-a");
    String topic = skill("BT_FX", 2); passed(a, topic, START.minus(Duration.ofDays(1)));
    String one = "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n", twoLines = "int a = 1;\nint b = 3;\nint c = 4;\nprint(a + b + c);\n";
    String threeLines = "int a = 0;\nint b = 3;\nint c = 4;\nprint(a + b + c);\n", spaces = "int a = 1;\n  int b = 2;   \nint c = 3;\n\nprint(a + b + c);\n";
    long fix = fixTask(topic, 2, "curated:fx:1", Map.of("три строки", threeLines, "только пробелы", spaces, "две строки", twoLines, "b равно 3", one));
    long id = startTest(admin, token, a, List.of("fix")).path("id").asLong();
    var item = adminTest(admin, id).path("items").get(0);
    assertEquals(fix, item.path("taskId").asLong());
    assertEquals(one, item.path("program").asText(), "the wrong solution with the fewest changed lines"); assertEquals("b равно 3", item.path("bugDescription").asText());
    assertEquals(FIX_REFERENCE, item.path("reference").asText());
    var student = read(token, get("/api/board/current")).path("test");
    assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "program"), fields(student.path("items").get(0)));
    assertEquals(one, student.path("items").get(0).path("program").asText()); assertEquals(one, student.path("answers").path("fix").asText(), "the editor starts with the buggy program");
    assertFalse(student.toString().contains("b равно 3"), "the bug is not told");
    // «Запустить» for the fix item: recorded with its item, the answer saved.
    read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"fix\",\"code\":\"RIGHT draft\"}"));
    expect(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"x\"}"), status().isBadRequest(), "INVALID_ITEM");
    var view = adminTest(admin, id);
    assertEquals("fix", view.path("runs").get(0).path("item").asText()); assertEquals("RIGHT draft", view.path("answers").path("fix").asText());
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"fix\":\"RIGHT fixed\"}"));
    view = adminTest(admin, id);
    assertTrue(view.path("results").get(0).path("passed").asBoolean()); assertEquals("fix", view.path("results").get(0).path("kind").asText());
    assertEquals("printed\n", view.path("results").get(0).path("console").path("stdout").asText());
    // Only bugs of more than two lines: this task is never a fix item (another reached topic is used).
    db.update("update tasks set wrong_json=? where id=?", json.writeValueAsString(List.of(Map.of("description", "три", "source", threeLines))), fix);
    String later = skill("BT_FX_LATER", 9); passed(a, later, START.minus(Duration.ofDays(1)));
    fixTask(later, 2, "curated:fx-later:1", Map.of("b равно 3", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n"));
    var other = adminTest(admin, startTest(admin, token, a, List.of("fix")).path("id").asLong()).path("items").get(0);
    assertNotEquals(fix, other.path("taskId").asLong(), "a bug of three lines is not a fix item");
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void fixRequiresAVisibleDifferenceOnTheInitialRun(Language language) throws Exception {
    String admin = login("admin", "admin-pass");
    String login = "visible-" + language.name().toLowerCase(Locale.ROOT);
    String token = createStudent(login, "Студент", "B-VISIBLE");
    String topic = skill("BT_VISIBLE_" + language, 2);
    db.update("update skills set language=? where code=?", language.name(), topic);
    String reference = language == Language.JAVA
        ? "public class Solution {\n public static void main(String[] args) {\n  int x = 1;\n  System.out.println(x > 0 ? 6 : 0);\n }\n}"
        : "x = 1\nprint(6 if x > 0 else 0)";
    String same = reference.replace("> 0", ">= 0");
    String different = reference.replace("> 0", "< 0");
    long task = fixTask(topic, 2, "curated:" + login + ":1", Map.of("a", same, "b", different));
    db.update("update tasks set language=?, reference_code=?, goal_json=? where id=?", language.name(), reference,
        json.writeValueAsString(Map.of("kind", "OUTPUT_TEXT", "expectedOutput", "6\n")), task);
    when(runner.console(language, same, "")).thenReturn(new PistonCodeRunner.Console("OK", "6\n", null, false));
    when(runner.console(language, different, "")).thenReturn(new PistonCodeRunner.Console("OK", "0\n", null, false));

    String callBody = json.writeValueAsString(Map.of("userId", studentId(login), "language", language.name(),
        "topicCodes", List.of(topic), "kinds", List.of("fix")));
    long id = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(callBody)).path("id").asLong();
    when(runner.console(language, different, "")).thenAnswer(call -> {
      now = now.plusSeconds(5);
      return new PistonCodeRunner.Console("OK", "0\n", null, false);
    });
    var started = read(token, post("/api/board/tests/{id}/start", id));
    assertEquals(different, started.path("answers").path("fix").asText());
    assertEquals(now.plusSeconds(120).toString(), started.path("endsAt").asText(), "selection time is outside the student's two minutes");
    finishNow(admin, id);

    db.update("update tasks set wrong_json=? where id=?", wrongJson(Map.of("невидимая ошибка", same)), task);
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(callBody),
        status().isBadRequest(), "NO_BOARD_TASK");

    // Older tasks can lack goal metadata. Compare with their runnable reference in that case.
    db.update("update tasks set goal_json=null where id=?", task);
    when(runner.console(language, reference, "")).thenReturn(new PistonCodeRunner.Console("OK", "6\n", null, false));
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(callBody),
        status().isBadRequest(), "NO_BOARD_TASK");
    when(runner.console(language, same, "")).thenReturn(PistonCodeRunner.Console.of("UNAVAILABLE", "offline"));
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(callBody),
        status().isBadRequest(), "BOARD_RUNNER_UNAVAILABLE");
  }

  @Test void fixPrefersAnotherTopicThanCodeAndATestNeverRepeatsAStory() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("tp-a", "Тагир", "T-1"); long a = studentId("tp-a");
    String nearer = skill("BT_TP_1", 2), farthest = skill("BT_TP_2", 2);
    passed(a, nearer, START.minus(Duration.ofDays(1))); passed(a, farthest, START.minus(Duration.ofDays(4)));
    long code = codeTask(farthest, 2, "CURATED", "curated:tp-code:1"); db.update("update tasks set reference_code=? where id=?", "starter " + code + "\n" + "x();\n".repeat(5), code);
    fixTask(farthest, 3, "curated:tp-fix-same:1", Map.of("b", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n"));
    long fixNearer = fixTask(nearer, 2, "curated:tp-fix-next:1", Map.of("b", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n"));
    var view = adminTest(admin, startTest(admin, token, a, List.of("fix", "code")).path("id").asLong());
    assertEquals(code, view.path("items").get(1).path("taskId").asLong(), "code: the farthest topic");
    assertEquals(fixNearer, view.path("items").get(0).path("taskId").asLong(), "fix: another topic than code's");
    finishNow(admin, view.path("id").asLong());

    // One topic only: code takes a story (difficulty 2, then 3), fix takes another story, never the other variant of code's.
    String token2 = createStudent("tp-b", "Тамара", "T-1"); long b = studentId("tp-b");
    String only = skill("BT_TP_ONLY", 2); passed(b, only, START.minus(Duration.ofDays(1)));
    var bug = Map.of("b", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n");
    long s1 = fixTask(only, 1, "curated:tp-s1:1", bug), s1b = fixTask(only, 1, "curated:tp-s1:2", bug), s2 = fixTask(only, 3, "curated:tp-s2:1", bug);
    for (int i = 0; i < 4; i++) {
      var v = adminTest(admin, startTest(admin, token2, b, List.of("fix", "code")).path("id").asLong());
      assertEquals(s2, v.path("items").get(1).path("taskId").asLong(), "code: difficulty 3 before 1");
      assertTrue(Set.of(s1, s1b).contains(v.path("items").get(0).path("taskId").asLong()), "fix: the same topic, another story");
      finishNow(admin, v.path("id").asLong());
    }
  }

  // ---------------------------------------------------------------- the call

  @Test void onlyTheCalledStudentStartsWhileTheCallIsActive() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("call-a", "Алия", "B-5"), other = createStudent("call-b", "Борис", "B-5");
    long a = studentId("call-a");
    simpleBank(a, "BT_CALL");
    var call = call(admin, a);
    assertEquals("CALLED", call.path("status").asText()); assertEquals(START.plus(Duration.ofMinutes(5)).toString(), call.path("expiresAt").asText());
    assertEquals(Set.of("id", "userId", "displayName", "status", "calledAt", "expiresAt", "startedAt", "endsAt", "pausedAt", "finishedAt", "suggestedGrade", "finalGrade", "assessmentStatus", "kinds", "durationSeconds", "source", "stationId", "stationName", "format"), fields(call));
    long id = call.path("id").asLong();
    var current = read(token, get("/api/board/current"));
    assertEquals(id, current.path("call").path("id").asLong()); assertTrue(current.path("test").isNull());
    assertEquals(Set.of("id", "calledAt", "expiresAt", "kinds", "durationSeconds", "canStart", "format"), fields(current.path("call"))); assertTrue(current.path("call").path("canStart").asBoolean());
    assertTrue(read(other, get("/api/board/current")).path("call").isNull(), "another student sees nothing");
    expect(other, post("/api/board/tests/{id}/start", id), status().isNotFound(), "BOARD_TEST_NOT_FOUND");

    // The call expires after 5 minutes.
    now = START.plus(Duration.ofMinutes(5)).plusSeconds(1);
    assertTrue(read(token, get("/api/board/current")).path("call").isNull());
    expect(token, post("/api/board/tests/{id}/start", id), status().isBadRequest(), "BOARD_CALL_EXPIRED");
    assertEquals("EXPIRED", adminTest(admin, id).path("status").asText());
    // The teacher gives it a minute more: the call is back.
    var extended = read(admin, post("/api/admin/board/tests/{id}/extend", id).contentType(MediaType.APPLICATION_JSON).content("{\"seconds\":60}"));
    assertEquals("CALLED", extended.path("status").asText()); assertEquals(now.plusSeconds(60).toString(), extended.path("expiresAt").asText());
    expect(admin, post("/api/admin/board/tests/{id}/extend", id).contentType(MediaType.APPLICATION_JSON).content("{\"seconds\":0}"), status().isBadRequest(), "INVALID_SECONDS");
    // Cancelled: the student cannot start; a recall is a new call.
    assertEquals("CANCELLED", read(admin, post("/api/admin/board/tests/{id}/cancel", id)).path("status").asText());
    expect(token, post("/api/board/tests/{id}/start", id), status().isBadRequest(), "BOARD_CALL_CANCELLED");
    var recalled = read(admin, post("/api/admin/board/tests/{id}/recall", id));
    long second = recalled.path("id").asLong();
    assertNotEquals(id, second); assertEquals("CALLED", recalled.path("status").asText()); assertEquals(a, recalled.path("userId").asLong());
    // A new call of the same student replaces the one not started yet.
    long third = call(admin, a).path("id").asLong();
    assertEquals("CANCELLED", adminTest(admin, second).path("status").asText());
    var started = read(token, post("/api/board/tests/{id}/start", third));
    assertEquals("STARTED", started.path("status").asText());
    assertEquals(now.toString(), started.path("startedAt").asText()); assertEquals(now.plus(Duration.ofMinutes(7)).toString(), started.path("endsAt").asText());
    assertEquals(started.path("items"), read(token, post("/api/board/tests/{id}/start", third)).path("items"), "starting again returns the same test");
    var running = read(token, get("/api/board/current"));
    assertTrue(running.path("call").isNull()); assertEquals(third, running.path("test").path("id").asLong());
    // The teacher extends a running test.
    assertEquals(now.plus(Duration.ofMinutes(8)).toString(), read(admin, post("/api/admin/board/tests/{id}/extend", third).contentType(MediaType.APPLICATION_JSON).content("{\"seconds\":60}")).path("endsAt").asText());
    expect(admin, post("/api/admin/board/tests/{id}/finish", second), status().isBadRequest(), "BOARD_TEST_NOT_STARTED");
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":987654,\"language\":\"JAVA\"}"), status().isNotFound(), "STUDENT_NOT_FOUND");
  }

  // ---------------------------------------------------------------- timer, checks, grades

  @Test void pausePersistsDraftAndFreezesDeadline() throws Exception {
    String admin = login("admin", "admin-pass"), token = createStudent("pause-a", "Пауза", "P-1");
    long user = studentId("pause-a"); simpleBank(user, "BT_PAUSE");
    long id = startTest(admin, token, user).path("id").asLong();
    now = START.plusSeconds(30);
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"draft\"}"));
    assertEquals(now.toString(), read(admin, post("/api/admin/board/tests/{id}/pause", id)).path("pausedAt").asText());
    now = START.plusSeconds(900);
    var paused = read(token, get("/api/board/current")).path("test");
    assertEquals("draft", paused.path("answers").path("code").asText());
    assertEquals(START.plusSeconds(30).toString(), paused.path("pausedAt").asText());
    read(admin, post("/api/admin/board/tests/{id}/extend", id).contentType(MediaType.APPLICATION_JSON).content("{\"seconds\":60}"));
    var resumed = read(admin, post("/api/admin/board/tests/{id}/resume", id));
    assertEquals(now.plusSeconds(450).toString(), resumed.path("endsAt").asText());
    assertTrue(resumed.path("pausedAt").isNull());
    assertEquals("draft", read(token, get("/api/board/current")).path("test").path("answers").path("code").asText());
  }

  @Test void concurrentExtensionsAndResumeDoNotLoseTime() throws Exception {
    String admin = login("admin", "admin-pass"), token = createStudent("race-clock", "Таймер", "P-2");
    long user = studentId("race-clock"); simpleBank(user, "BT_RACE_CLOCK");
    long id = startTest(admin, token, user).path("id").asLong();
    now = START.plusSeconds(10);
    board.pause(id, true);
    now = START.plusSeconds(110);
    var pool = java.util.concurrent.Executors.newFixedThreadPool(4);
    var start = new java.util.concurrent.CountDownLatch(1);
    try {
      var futures = new java.util.ArrayList<java.util.concurrent.Future<?>>();
      for (int i = 0; i < 3; i++) futures.add(pool.submit(() -> { start.await(); board.extend(id, Map.of("seconds", 60)); return null; }));
      futures.add(pool.submit(() -> { start.await(); board.pause(id, false); return null; }));
      start.countDown();
      for (var future : futures) future.get(10, java.util.concurrent.TimeUnit.SECONDS);
    } finally { pool.shutdownNow(); }
    var result = adminTest(admin, id);
    assertEquals(START.plusSeconds(700).toString(), result.path("endsAt").asText());
    assertTrue(result.path("pausedAt").isNull());
  }

  @Test void theServerFinishesATestAfterItsTimeWithTheLastAutosave() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("tm-a", "Тимур", "B-6"); long a = studentId("tm-a");
    simpleBank(a, "BT_TM");
    int credits = count("select count(*) from successful_task_credit where user_id=?", a), submissions = count("select count(*) from submissions");
    var test = startTest(admin, token, a); long id = test.path("id").asLong();
    var solution = texts(adminTest(admin, id).path("items").get(0).path("solution"));
    assertEquals(START.toString(), read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(Map.of("code", "first try")))).path("savedAt").asText());
    now = START.plus(Duration.ofMinutes(7)).plusSeconds(10); // after the end, inside the grace
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", "RIGHT at last", "parsons", solution))));
    var running = read(token, get("/api/board/current")).path("test");
    assertEquals("STARTED", running.path("status").asText()); assertEquals("RIGHT at last", running.path("answers").path("code").asText());
    assertTrue(running.path("answers").path("fix").asText().contains("int b = 3;"), "fields not sent keep their value");
    now = START.plus(Duration.ofMinutes(7)).plusSeconds(16);
    expect(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"late\"}"), status().isBadRequest(), "BOARD_TEST_OVER");
    var current = read(token, get("/api/board/current"));
    assertTrue(current.path("test").isNull(), "finished by the server"); assertTrue(current.path("call").isNull());
    var view = checked(admin, id);
    assertEquals("FINISHED", view.path("status").asText()); assertEquals(now.toString(), view.path("finishedAt").asText());
    assertEquals("RIGHT at last", view.path("answers").path("code").asText(), "the last autosave");
    assertEquals(List.of("parsons", "fix", "code"), view.path("results").findValuesAsText("kind"));
    assertTrue(view.path("results").get(0).path("passed").asBoolean()); assertFalse(view.path("results").get(1).path("passed").asBoolean(), "the bug was left in");
    assertTrue(view.path("results").get(2).path("passed").asBoolean()); assertEquals("printed\n", view.path("results").get(2).path("console").path("stdout").asText());
    assertEquals("3", view.path("ruleGrade").asText(), "parsons and code: 1 + 3 of 6 points, 66.7 % → 3");
    assertEquals(credits, count("select count(*) from successful_task_credit where user_id=?", a), "nothing is credited");
    assertEquals(submissions, count("select count(*) from submissions"), "no submissions");
    expect(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"), status().isBadRequest(), "BOARD_TEST_OVER");
    assertTrue(read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"late\"}")).path("finished").asBoolean(), "a late submit is answered, not applied");
    assertEquals("RIGHT at last", adminTest(admin, id).path("answers").path("code").asText());
  }

  @Test void theChecksAndTheWeightedGradeWithoutTheLlm() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("pc-a", "Полина", "B-7"); long a = studentId("pc-a");
    simpleBank(a, "BT_PC");
    var test = startTest(admin, token, a); long id = test.path("id").asLong();
    var run = read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT draft\"}"));
    assertEquals("printed\n", run.path("console").path("stdout").asText());
    expect(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"  \"}"), status().isBadRequest(), "EMPTY_SOURCE");
    now = now.plusSeconds(100);
    var finished = read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(Map.of("code", "RIGHT final", "fix", "RIGHT fixed", "parsons", texts(adminTest(admin, id).path("items").get(0).path("solution"))))));
    assertEquals(Map.of("finished", true), json.convertValue(finished, Map.class));
    var view = adminTest(admin, id);
    assertEquals("FINISHED", view.path("status").asText()); assertEquals("RIGHT final", view.path("answers").path("code").asText());
    assertEquals(1, view.path("runs").size()); assertEquals("RIGHT draft", view.path("runs").get(0).path("code").asText()); assertEquals("code", view.path("runs").get(0).path("item").asText());
    assertEquals("OK", view.path("runs").get(0).path("console").path("status").asText());
    assertTrue(view.path("floor").isNull(), "no plan: no item from the minimum, no floor");
    assertEquals("5", view.path("ruleGrade").asText()); assertEquals("5", view.path("suggestedGrade").asText());
    assertEquals(6, view.path("score").path("points").asDouble()); assertEquals(6, view.path("score").path("max").asInt()); assertEquals(100, view.path("score").path("percent").asDouble());
    assertEquals(List.of("parsons", "fix", "code"), view.path("score").path("items").findValuesAsText("kind"));
    assertEquals(List.of(1, 2, 3), view.path("score").path("items").findValues("weight").stream().map(JsonNode::asInt).toList());
    assertEquals("UNAVAILABLE", view.path("assessment").path("status").asText()); assertFalse(view.path("assessment").path("error").asText().isBlank());
    assertEquals("UNAVAILABLE", view.path("assessmentStatus").asText());
    verify(generator, never()).assessBoardTest(anyLong(), any());

    // Only the code right: 3 of 6 points → 3; only parsons: 1 of 6 → 2.
    db.update("update users set session_participant=0 where id=?", a);
    long id2 = startTest(admin, token, a).path("id").asLong();
    read(token, post("/api/board/tests/{id}/finish", id2).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\",\"fix\":\"nope\"}"));
    var v2 = adminTest(admin, id2);
    assertTrue(v2.path("paceStatus").isNull());
    assertFalse(v2.path("results").get(1).path("passed").asBoolean()); assertEquals("Неверный вывод программы", v2.path("results").get(1).path("output").asText());
    assertEquals("3", v2.path("ruleGrade").asText()); assertEquals("3", v2.path("suggestedGrade").asText()); assertEquals(50, v2.path("score").path("percent").asDouble());
    long id3 = startTest(admin, token, a).path("id").asLong();
    read(token, post("/api/board/tests/{id}/finish", id3).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("parsons", texts(adminTest(admin, id3).path("items").get(0).path("solution"))))));
    assertEquals("2", adminTest(admin, id3).path("ruleGrade").asText()); assertEquals(16.7, adminTest(admin, id3).path("score").path("percent").asDouble());
  }

  @Test void aTestOfTheFirstVersionWithAnOutputItemStillOpens() throws Exception {
    String admin = login("admin", "admin-pass");
    createStudent("v1-a", "Вера", "B-11"); long a = studentId("v1-a");
    long id = db.queryForObject("insert into board_tests(user_id,group_name,language,status,called_at,call_expires_at,started_at,ends_at,finished_at,items_json,answers_json,runs_json,results_json,rule_grade,suggested_grade,assessment_json) "
        + "values(?,'B-11','JAVA','FINISHED','2026-10-15T12:44:56Z','2026-10-15T12:49:56Z','2026-10-15T12:45:03Z','2026-10-15T12:51:03Z','2026-10-15T12:50:00Z',?,?,'[]',?,'3','3',?) returning id", Long.class, a,
        "[{\"kind\":\"code\",\"title\":\"t\",\"statement\":\"s\",\"starterCode\":\"\"},{\"kind\":\"output\",\"program\":\"p\",\"expectedOutput\":\"x\"}]",
        "{\"code\":\"c\",\"output\":\"x\"}", "[{\"kind\":\"code\",\"passed\":true},{\"kind\":\"output\",\"passed\":true}]",
        "{\"status\":\"UNAVAILABLE\",\"summary\":null,\"items\":[],\"error\":\"off\"}");
    var view = adminTest(admin, id);
    assertEquals(1, view.path("score").path("items").size(), "the output item has no score today");
    assertEquals(100, view.path("score").path("percent").asDouble());
  }

  @Test void theTopicsRangeFromTheMinimumForTodayToTheStudentsFarthestTopicAndTheMinimumDoneGivesAtLeastFour() throws Exception {
    String admin = login("admin", "admin-pass");
    db.update("update tasks set active=0"); // only this test's tasks: the minimum is the course's first half
    String token = createStudent("rg-a", "Раиса", "B-RANGE"), behind = createStudent("rg-b", "Ринат", "B-RANGE");
    long a = studentId("rg-a"), b = studentId("rg-b");
    String min = skill("BT_RG_MIN", 0), a1 = skill("BT_RG_A1", 999), a2 = skill("BT_RG_A2", 999), a3 = skill("BT_RG_A3", 999), beyond = skill("BT_RG_BEYOND", 999);
    for (String t : List.of(a1, a2, a3)) { passed(a, t, START.minus(Duration.ofDays(30))); confirm(a, t); } // passed() leaves no credits for the analytics
    var bug = Map.of("b равно 3", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n");
    long minParsons = parsonsTask(min, 3, "curated:rg-min-parsons:1", true), minFix = fixTask(min, 1, "curated:rg-min-fix:1", bug), minCode = codeTask(min, 2, "CURATED", "curated:rg-min-code:1");
    db.update("update tasks set reference_code=? where id=?", "starter " + minCode + "\n" + "x();\n".repeat(5), minCode);
    long fix1 = fixTask(a1, 2, "curated:rg-a1-fix:1", bug), fix2 = fixTask(a2, 2, "curated:rg-a2-fix:1", bug), code3 = codeTask(a3, 2, "CURATED", "curated:rg-a3-code:1");
    codeTask(beyond, 2, "CURATED", "curated:rg-beyond:1"); fixTask(beyond, 2, "curated:rg-beyond-fix:1", bug);
    // The session in 30 days, the group's first lesson 30 days ago: the minimum is the first half of the course.
    db.update("insert into app_settings(key,value) values('session_date',?) on conflict(key) do update set value=excluded.value", LocalDate.ofInstant(START, ZoneOffset.UTC).plusDays(30).toString());
    try {
      int total = count("select count(*) from skills where language='JAVA'");
      var board = read(admin, get("/api/admin/board").param("group", "B-RANGE").param("language", "JAVA"));
      assertEquals(BoardTests.minimum(total, LocalDate.ofInstant(START, ZoneOffset.UTC).minusDays(30), LocalDate.ofInstant(START, ZoneOffset.UTC).plusDays(30), LocalDate.ofInstant(START, ZoneOffset.UTC)),
          board.path("pace").path("topics").asInt()); assertEquals(total, board.path("pace").path("total").asInt());
      var day = LocalDate.ofInstant(START, ZoneOffset.UTC).minusDays(20);
      var planned = read(admin, get("/api/admin/board/topics").param("group", "B-RANGE").param("language", "JAVA").param("date", day.toString()));
      int expected = BoardTests.minimum(total, LocalDate.ofInstant(START, ZoneOffset.UTC).minusDays(30), LocalDate.ofInstant(START, ZoneOffset.UTC).plusDays(30), day);
      assertEquals(expected, planned.path("planTopics").size());
      assertTrue(planned.path("topics").size() >= expected);
      var dated = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("userId", a, "language", "JAVA", "kinds", List.of("code"), "planDate", day.toString()))));
      long datedId = dated.path("id").asLong();
      var snapshot = json.readTree(db.queryForObject("select selection_json from board_tests where id=?", String.class, datedId));
      assertEquals(expected, snapshot.path("minimum").size());
      assertEquals(day.toString(), snapshot.path("date").asText());
      expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("userId", a, "language", "JAVA", "planDate", "not-a-date"))), status().isBadRequest(), "INVALID_DATE");
      assertEquals("CALLED", db.queryForObject("select status from board_tests where id=?", String.class, datedId), "invalid date must not cancel an existing call");
      var recalledDate = read(admin, post("/api/admin/board/tests/{id}/recall", datedId));
      long recalledDateId = recalledDate.path("id").asLong();
      assertEquals(snapshot, json.readTree(db.queryForObject("select selection_json from board_tests where id=?", String.class, recalledDateId)), "recall keeps the selected plan");
      var startedDate = read(token, post("/api/board/tests/{id}/start", recalledDateId));
      assertEquals(1, startedDate.path("items").size());
      assertEquals(minCode, adminTest(admin, recalledDateId).path("items").get(0).path("taskId").asLong(), "dated plan never selects a reached topic beyond the plan");
      read(admin, post("/api/admin/board/tests/{id}/cancel", recalledDateId));
      // Each member's standing as in «Прогресс»: the lag behind the plan line and the farthest closed topic.
      var standing = member(board, "rg-a");
      assertEquals(board.path("pace").path("topics").asInt() - 3, standing.path("lag").asInt()); assertEquals("BEHIND", standing.path("status").asText());
      assertEquals("Тема " + a3, standing.path("farthest").asText());
      assertTrue(member(board, "rg-b").path("lag").isNull(), "no lesson yet — not in the session, as in «Прогресс»");
      // Ahead of the minimum: code from the farthest topic, fix from the middle of the topics above the minimum, parsons from the minimum.
      var called = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("userId", a, "language", "JAVA", "source", "LEVEL"))));
      assertEquals("RANGE", called.path("source").asText(), "one rule; an older client's source is ignored");
      long id = read(token, post("/api/board/tests/{id}/start", called.path("id").asLong())).path("id").asLong();
      var items = adminTest(admin, id).path("items");
      assertEquals(minParsons, items.get(0).path("taskId").asLong()); assertEquals("minimum", items.get(0).path("zone").asText());
      assertEquals(fix2, items.get(1).path("taskId").asLong(), "the middle of A1..A3"); assertEquals("above", items.get(1).path("zone").asText());
      assertEquals(code3, items.get(2).path("taskId").asLong(), "the farthest topic, never beyond it"); assertEquals("above", items.get(2).path("zone").asText());
      var floor = adminTest(admin, id).path("floor"); assertEquals(4, floor.path("grade").asInt()); assertTrue(floor.path("met").isNull(), "not checked yet");
      // The minimum right, the harder topics wrong: 1 of 6 points → 2 by the checks, at least 4 suggested.
      read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON)
          .content(json.writeValueAsString(Map.of("parsons", texts(items.get(0).path("solution")), "fix", "nope", "code", "nope"))));
      var view = adminTest(admin, id);
      assertEquals("2", view.path("ruleGrade").asText()); assertEquals("4", view.path("suggestedGrade").asText()); assertTrue(view.path("floor").path("met").asBoolean());
      // The minimum wrong: no floor.
      long id2 = read(token, post("/api/board/tests/{id}/start", call(admin, a).path("id").asLong())).path("id").asLong();
      read(token, post("/api/board/tests/{id}/finish", id2).contentType(MediaType.APPLICATION_JSON).content("{\"fix\":\"RIGHT\",\"code\":\"nope\"}"));
      var v2 = adminTest(admin, id2); assertFalse(v2.path("floor").path("met").asBoolean()); assertEquals("2", v2.path("suggestedGrade").asText(), "only the fix: 2 of 6 points");
      // At or below the minimum: everything from the minimum, even unreached; no floor.
      long id3 = read(behind, post("/api/board/tests/{id}/start", call(admin, b).path("id").asLong())).path("id").asLong();
      var behindItems = adminTest(admin, id3).path("items");
      assertEquals(List.of(minParsons, minFix, minCode), List.of(behindItems.get(0).path("taskId").asLong(), behindItems.get(1).path("taskId").asLong(), behindItems.get(2).path("taskId").asLong()));
      for (var item : behindItems) assertEquals("minimum", item.path("zone").asText());
      assertTrue(adminTest(admin, id3).path("floor").isNull());
      assertTrue(fix1 > 0);
    } finally { db.update("delete from app_settings where key='session_date'"); }
  }

  @Test void manuallyChosenTopicsConstrainCallRecallAndReplacement() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("manual-a", "Мира", "B-MANUAL"); long user = studentId("manual-a");
    String chosen = skill("BT_MANUAL", 999), outside = skill("BT_MANUAL_OUTSIDE", 999);
    long first = codeTask(chosen, 2, "CURATED", "curated:manual-a:1");
    long second = codeTask(chosen, 2, "CURATED", "curated:manual-b:1");
    codeTask(outside, 2, "CURATED", "curated:manual-outside:1");
    var body = Map.of("userId", user, "language", "JAVA", "kinds", List.of("code"), "topicCodes", List.of(chosen));
    long id = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body))).path("id").asLong();
    expect(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"fix\"]}"), status().isBadRequest(), "NO_BOARD_TASK");
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("userId", user, "language", "JAVA", "topicCodes", List.of("UNKNOWN")))), status().isBadRequest(), "INVALID_TOPICS");
    assertEquals("CALLED", db.queryForObject("select status from board_tests where id=?", String.class, id));
    long recalled = read(admin, post("/api/admin/board/tests/{id}/recall", id)).path("id").asLong();
    var student = read(token, post("/api/board/tests/{id}/start", recalled));
    assertFalse(student.toString().contains("reference"));
    var item = adminTest(admin, recalled).path("items").get(0);
    assertEquals(chosen, item.path("skillCode").asText());
    assertTrue(Set.of(first, second).contains(item.path("taskId").asLong()));
    var replacement = read(admin, post("/api/admin/board/tests/{id}/items/code/replace", recalled)).path("items").get(0);
    assertEquals(chosen, replacement.path("skillCode").asText());
    assertNotEquals(item.path("taskId").asLong(), replacement.path("taskId").asLong());
    expect(admin, post("/api/admin/board/tests/{id}/items/code/replace", recalled), status().isBadRequest(), "NO_BOARD_TASK");
  }

  @Test void theMinimumForTodayIsAUniformPlanFromTheGroupsFirstLessonToTheSession() {
    LocalDate start = LocalDate.parse("2041-09-01"), session = LocalDate.parse("2042-01-10");   // 131 days
    assertEquals(1, BoardTests.minimum(44, start, session, start), "the first day: at least one topic");
    assertEquals(22, BoardTests.minimum(44, start, session, start.plusDays(65)), "44 × 65 / 131 = 21.8 → 22");
    assertEquals(44, BoardTests.minimum(44, start, session, session)); assertEquals(44, BoardTests.minimum(44, start, session, session.plusDays(3)));
    assertEquals(1, BoardTests.minimum(44, start, session, start.plusDays(1)), "44 / 131 → 1");
    assertEquals(0, BoardTests.minimum(0, start, session, start.plusDays(10)));
  }

  @Test void theBrowserThatStartedTheTestOwnsItAndAnotherOneCannotOverwriteTheAnswers() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("dev-a", "Дина", "B-DEV"); long a = studentId("dev-a");
    simpleBank(a, "BT_DEV");
    long id = call(admin, a).path("id").asLong();
    // The board PC starts the test; the student's own PC (another browser of the same account) only sees that it runs elsewhere.
    var started = read(token, post("/api/board/tests/{id}/start", id).header("X-Board-Device", "board-pc"));
    assertFalse(started.path("items").isMissingNode());
    var other = read(token, get("/api/board/current").header("X-Board-Device", "own-pc")).path("test");
    assertEquals(Set.of("id", "status", "startedAt", "endsAt", "pausedAt", "now", "elsewhere", "format"), fields(other)); assertTrue(other.path("elsewhere").asBoolean());
    assertTrue(read(token, get("/api/board/current").header("X-Board-Device", "board-pc")).path("test").path("elsewhere").isMissingNode());
    assertTrue(read(token, post("/api/board/tests/{id}/start", id).header("X-Board-Device", "own-pc")).path("elsewhere").asBoolean(), "a second start does not take it over");
    read(token, put("/api/board/tests/{id}/answers", id).header("X-Board-Device", "board-pc").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"SOLVED\"}"));
    // The race at 0:00: the idle screen submits its blank state — refused, and so are its saves and runs.
    expect(token, post("/api/board/tests/{id}/finish", id).header("X-Board-Device", "own-pc").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\",\"fix\":\"\",\"parsons\":[]}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    expect(token, put("/api/board/tests/{id}/answers", id).header("X-Board-Device", "own-pc").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    expect(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    expect(token, post("/api/board/tests/{id}/run", id).header("X-Board-Device", "own-pc").contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"x\"}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    assertEquals("SOLVED", adminTest(admin, id).path("answers").path("code").asText());
    // The board PC finishes with only what it changed since the last autosave: the rest stays.
    read(token, post("/api/board/tests/{id}/finish", id).header("X-Board-Device", "board-pc").contentType(MediaType.APPLICATION_JSON).content("{}"));
    var view = checked(admin, id);
    assertEquals("FINISHED", view.path("status").asText()); assertEquals("SOLVED", view.path("answers").path("code").asText());
    assertTrue(read(token, get("/api/board/current").header("X-Board-Device", "own-pc")).path("test").isNull(), "the other screen goes back once the test is over");
  }

  @Test void theWeightedGradeRule() {
    assertEquals(5, BoardItems.grade(90)); assertEquals(4, BoardItems.grade(89.9)); assertEquals(4, BoardItems.grade(75)); assertEquals(3, BoardItems.grade(50)); assertEquals(2, BoardItems.grade(49.9));
    var partlyCode = Map.<String, Object>of("status", "DONE", "items", List.of(Map.of("item", "code", "verdict", "частично верно"), Map.of("item", "fix", "verdict", "частично верно")));
    // All three, the code partly right: 1 + 2 + 1.5 = 4.5 of 6 → 75 % → 4; by the checks alone 3 of 6 → 3. A partial verdict of a passed item changes nothing.
    var all = List.of(result("parsons", true), result("fix", true), result("code", false));
    assertEquals(4, BoardTests.grade(all, partlyCode)); assertEquals(3, BoardTests.grade(all, null));
    assertEquals(Map.of("parsons", 1.0, "fix", 1.0, "code", 0.5), BoardTests.scores(all, partlyCode));
    // Only the code, partly right: 1.5 of 3 → 50 % → 3.
    assertEquals(3, BoardTests.grade(List.of(result("code", false)), partlyCode));
    // Parsons and fix, only parsons right: 1 of 3 → 2; an UNAVAILABLE assessment gives no partial scores.
    assertEquals(2, BoardTests.grade(List.of(result("parsons", true), result("fix", false)), null));
    assertEquals(2, BoardTests.grade(List.of(result("parsons", true), result("fix", false)), Map.of("status", "UNAVAILABLE", "items", List.of(Map.of("item", "fix", "verdict", "частично верно")))));
    assertEquals(3, BoardTests.grade(List.of(result("parsons", true), result("fix", false)), partlyCode), "the fix partly right: 1 + 1 of 3, 66.7 % → 3");
    // «верно» by the LLM for a failed item (e.g. only the format of the output differs) gives the whole weight: 1 + 2 + 3 → 5;
    // the rule grade stays by the checks alone. A verdict of an item that is not in the test changes nothing.
    var rightCode = Map.<String, Object>of("status", "DONE", "items", List.of(Map.of("item", "code", "verdict", "верно"), Map.of("item", "fix", "verdict", "неверно")));
    assertEquals(Map.of("parsons", 1.0, "fix", 1.0, "code", 1.0), BoardTests.scores(all, rightCode)); assertEquals(5, BoardTests.grade(all, rightCode));
    assertEquals(2, BoardTests.grade(List.of(result("parsons", true), result("fix", false)), rightCode), "«неверно» of the fix: 1 of 3");
    assertEquals(3, BoardTests.grade(all, Map.of("status", "UNAVAILABLE", "items", List.of(Map.of("item", "code", "verdict", "верно")))), "an UNAVAILABLE assessment gives nothing: 3 of 6 → 3");
    // The floor (a student ahead of the minimum): every item from the minimum counts fully → at least 4; the pace caps nothing.
    var ahead = List.<Map<String, Object>>of(Map.of("kind", "parsons", "zone", "minimum"), Map.of("kind", "fix", "zone", "above"), Map.of("kind", "code", "zone", "above"));
    var failedAbove = List.of(result("parsons", true), result("fix", false), result("code", false));
    assertEquals(2, BoardTests.grade(failedAbove, null)); assertEquals(true, BoardTests.floor(ahead, BoardTests.scores(failedAbove, null)));
    assertEquals(4, BoardTests.suggested(ahead, failedAbove, null), "the minimum done, the harder topics not: 4");
    assertEquals(5, BoardTests.suggested(ahead, all, rightCode), "the floor never lowers");
    var failedMinimum = List.of(result("parsons", false), result("fix", true), result("code", true));
    assertEquals(false, BoardTests.floor(ahead, BoardTests.scores(failedMinimum, null))); assertEquals(4, BoardTests.suggested(ahead, failedMinimum, null), "5 of 6 → 4, no floor needed");
    var onlyMinimum = List.<Map<String, Object>>of(Map.of("kind", "parsons", "zone", "minimum"), Map.of("kind", "fix", "zone", "minimum"), Map.of("kind", "code", "zone", "minimum"));
    assertNull(BoardTests.floor(onlyMinimum, BoardTests.scores(failedAbove, null)), "not ahead: no floor"); assertEquals(2, BoardTests.suggested(onlyMinimum, failedAbove, null));
    assertNull(BoardTests.floor(List.of(Map.of("kind", "parsons"), Map.of("kind", "code")), BoardTests.scores(failedAbove, null)), "a test before the zones");
  }

  @Test void theLlmVerdictsRaiseTheSuggestedGradeAndTheTeacherGrades() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("llm-a", "Лейла", "B-8"); long a = studentId("llm-a");
    simpleBank(a, "BT_LLM");
    when(generator.available()).thenReturn(true);
    when(generator.assessBoardTest(eq(a), any())).thenReturn(new BoardAssessment("Подход верный, не хватает «;».",
        List.of(new BoardAssessment.Item("parsons", "верно", "Порядок верный."), new BoardAssessment.Item("fix", "верно", "Исправлено."),
            new BoardAssessment.Item("code", "частично верно", "Строка 3: пропущена «;».")), List.of("Зачем здесь цикл?", "Что будет при n = 0?"),
        "Программу ты собрал и ошибку нашёл. В своём коде проверяй «;» в конце строк."));
    var test = startTest(admin, token, a); long id = test.path("id").asLong();
    var item = adminTest(admin, id).path("items");
    for (int i = 1; i <= 12; i++) read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"" + (i % 2 == 0 ? "code" : "fix") + "\",\"code\":\"run " + i + "\"}"));
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(Map.of("parsons", texts(item.get(0).path("solution")), "fix", "RIGHT", "code", "almost"))));
    var view = assessed(admin, id);
    assertEquals(Set.of("status", "summary", "items", "questions", "studentComment", "error"), fields(view.path("assessment")));
    assertEquals("Программу ты собрал и ошибку нашёл. В своём коде проверяй «;» в конце строк.", view.path("assessment").path("studentComment").asText(), "the draft for the student");
    assertTrue(view.path("comment").isNull(), "the draft is not the comment until the teacher saves it");
    assertEquals("DONE", view.path("assessment").path("status").asText()); assertEquals("Подход верный, не хватает «;».", view.path("assessment").path("summary").asText());
    assertEquals("частично верно", view.path("assessment").path("items").get(2).path("verdict").asText());
    assertEquals(List.of("Зачем здесь цикл?", "Что будет при n = 0?"), texts(view.path("assessment").path("questions")), "the oral questions are stored");
    assertEquals("3", view.path("ruleGrade").asText(), "by the checks: 3 of 6 points");
    assertEquals(4.5, view.path("score").path("points").asDouble()); assertEquals(75, view.path("score").path("percent").asDouble());
    assertEquals(0.5, view.path("score").path("items").get(2).path("score").asDouble());
    assertEquals("4", view.path("suggestedGrade").asText(), "the partial verdict raises the suggested grade; the pace caps nothing");
    read(admin, post("/api/admin/board/tests/{id}/assess", id));
    view = assessed(admin, id);
    assertEquals("4", view.path("suggestedGrade").asText()); assertEquals("3", view.path("ruleGrade").asText());
    var request = ArgumentCaptor.forClass(BoardAssessmentRequest.class);
    verify(generator, times(2)).assessBoardTest(eq(a), request.capture());
    var r = request.getValue();
    assertEquals(3, r.ruleGrade(), "the LLM gets the grade by the checks alone");
    assertEquals(List.of("parsons", "fix", "code"), r.items().stream().map(BoardAssessmentRequest.Item::kind).toList());
    assertEquals(List.of(1, 2, 3), r.items().stream().map(BoardAssessmentRequest.Item::weight).toList());
    var parsons = r.items().get(0);
    assertEquals(BLOCK, parsons.lines()); assertEquals(EXTRA, parsons.extraLine()); assertEquals(assembled(BLOCK), parsons.answer()); assertTrue(parsons.passed());
    var fix = r.items().get(1);
    assertTrue(fix.program().contains("int b = 3;")); assertEquals("b равно 3", fix.bugDescription()); assertEquals("RIGHT", fix.answer());
    var code = r.items().get(2);
    assertEquals("almost", code.answer()); assertFalse(code.passed()); assertEquals("Неверный вывод программы", code.checkOutput());
    assertEquals(BoardTests.LLM_RUNS, r.runs().size(), "the last ten runs");
    assertEquals("run 3", r.runs().getFirst().code()); assertEquals("fix", r.runs().getFirst().item()); assertEquals("run 12", r.runs().getLast().code()); assertEquals("code", r.runs().getLast().item());
    assertEquals(12, view.path("runs").size(), "all runs are kept");

    // The teacher's grade and comment, changeable any time; the student sees only date, grade and comment.
    var graded = read(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"5\",\"comment\":\"  Молодец \"}"));
    assertEquals("5", graded.path("finalGrade").asText()); assertEquals("Молодец", graded.path("comment").asText()); assertEquals(now.toString(), graded.path("gradedAt").asText());
    expect(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"6\"}"), status().isBadRequest(), "INVALID_GRADE");
    expect(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"comment\":\"" + "я".repeat(1001) + "\"}"), status().isBadRequest(), "INVALID_COMMENT");
    assertEquals("4", read(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"4\"}")).path("finalGrade").asText());
    var grades = read(token, get("/api/board/grades").param("language", "JAVA"));
    assertEquals(Set.of("grades"), fields(grades)); assertEquals(1, grades.path("grades").size());
    assertEquals(Set.of("id", "date", "grade", "comment", "report", "format"), fields(grades.path("grades").get(0)));
    assertEquals("2041-03-01", grades.path("grades").get(0).path("date").asText()); assertEquals("4", grades.path("grades").get(0).path("grade").asText());
    assertEquals("Молодец", grades.path("grades").get(0).path("comment").asText());
    // The report (shown by default): per item the statement, the student's own answer, the verdict with the LLM, the check
    // message — never the reference, the solution order, the bug, the LLM's explanations or the points.
    when(generator.assessBoardTest(eq(a), argThat(req -> req != null && "Повтори циклы".equals(req.commentWish()))))
        .thenReturn(new BoardAssessment("Другая оценка", List.of(), List.of(), "Повтори циклы и попробуй ещё раз."));
    var guided = read(admin, post("/api/admin/board/tests/{id}/comment-draft", id).contentType(MediaType.APPLICATION_JSON).content("{\"wish\":\"Повтори циклы\"}"));
    assertEquals("Повтори циклы и попробуй ещё раз.", guided.path("comment").asText());
    var unchanged = adminTest(admin, id);
    assertEquals(view.path("assessment"), unchanged.path("assessment"));
    assertEquals("4", unchanged.path("finalGrade").asText());
    assertEquals("Молодец", unchanged.path("comment").asText());
    var report = grades.path("grades").get(0).path("report");
    assertEquals(3, report.size()); assertTrue(adminTest(admin, id).path("reportVisible").asBoolean(), "shown by default");
    for (var entry : report) assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "answer", "verdict", "passed", "check", "extraUsed", "accepted"), fields(entry));
    assertEquals(List.of("parsons", "fix", "code"), List.of(report.get(0).path("kind").asText(), report.get(1).path("kind").asText(), report.get(2).path("kind").asText()));
    assertEquals(List.of("верно", "верно", "частично верно"), List.of(report.get(0).path("verdict").asText(), report.get(1).path("verdict").asText(), report.get(2).path("verdict").asText()));
    assertEquals(assembled(BLOCK), report.get(0).path("answer").asText()); assertFalse(report.get(0).path("extraUsed").asBoolean());
    assertEquals("RIGHT", report.get(1).path("answer").asText()); assertTrue(report.get(1).path("extraUsed").isNull());
    assertEquals("almost", report.get(2).path("answer").asText()); assertFalse(report.get(2).path("passed").asBoolean());
    assertEquals("Неверный вывод программы", report.get(2).path("check").asText());
    String shown = grades.toString();
    assertFalse(shown.contains("b равно 3") || shown.contains("Строка 3: пропущена") || shown.contains("solution") || shown.contains("reference") || shown.contains("points"), shown);
    expect(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"reportVisible\":\"yes\"}"), status().isBadRequest(), "INVALID_REPORT_VISIBLE");
    var hidden = read(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"reportVisible\":false}"));
    assertFalse(hidden.path("reportVisible").asBoolean()); assertEquals("4", hidden.path("finalGrade").asText(), "only the fields sent change");
    var withoutReport = read(token, get("/api/board/grades").param("language", "JAVA")).path("grades").get(0);
    assertTrue(withoutReport.path("report").isNull()); assertEquals("Молодец", withoutReport.path("comment").asText());
    assertEquals(0, read(token, get("/api/board/grades").param("language", "PYTHON")).path("grades").size());
    var cleared = read(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":null}"));
    assertTrue(cleared.path("finalGrade").isNull()); assertEquals("Молодец", cleared.path("comment").asText(), "only the fields sent change");
    assertEquals(0, read(token, get("/api/board/grades")).path("grades").size(), "no final grade, nothing to show");

    // The assessment again, now with the LLM failing: UNAVAILABLE with the reason, the suggested grade by the checks.
    when(generator.assessBoardTest(eq(a), any())).thenThrow(new LlmUnavailableException("Codex App Server недоступен: timeout"));
    read(admin, post("/api/admin/board/tests/{id}/assess", id));
    var failed = assessed(admin, id);
    assertEquals("UNAVAILABLE", failed.path("assessment").path("status").asText()); assertEquals("Codex App Server недоступен: timeout", failed.path("assessment").path("error").asText());
    assertEquals(0, failed.path("assessment").path("questions").size());
    assertEquals("3", failed.path("ruleGrade").asText()); assertEquals("3", failed.path("suggestedGrade").asText(), "no partial verdicts without the LLM");
    assertEquals(3, failed.path("score").path("points").asDouble());
  }

  @Test void theAssessmentRunsLaterOnAPlatformThread() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("bg-a", "Булат", "B-10"); long a = studentId("bg-a");
    simpleBank(a, "BT_BG");
    var thread = new java.util.concurrent.atomic.AtomicReference<Thread>(); var called = new java.util.concurrent.CountDownLatch(1); var release = new java.util.concurrent.CountDownLatch(1);
    when(generator.available()).thenReturn(true);
    when(generator.assessBoardTest(eq(a), any())).thenAnswer(i -> { thread.set(Thread.currentThread()); called.countDown(); release.await(); return new BoardAssessment("Есть ошибки.", List.of(), List.of()); });
    long id = startTest(admin, token, a).path("id").asLong();
    board.runBackgroundWorkWith(null);
    try {
      read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\"}"));
      assertTrue(called.await(5, java.util.concurrent.TimeUnit.SECONDS), "the LLM is asked after the finish");
      assertFalse(thread.get().isVirtual(), "a platform thread"); assertTrue(thread.get().getName().startsWith("board-"), thread.get().getName());
      assertEquals("PENDING", adminTest(admin, id).path("assessment").path("status").asText(), "the finish does not wait for the LLM");
      release.countDown();
      Thread.sleep(300); // the background thread stores the assessment; nothing else touches the database meanwhile
      assertEquals("DONE", adminTest(admin, id).path("assessment").path("status").asText());
    } finally { release.countDown(); board.runBackgroundWorkWith(Runnable::run); }
  }

  @Test void theStudentNeverSeesTheSolutionTheTaskOrTheAssessment() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("lk-a", "Лука", "B-9"); long a = studentId("lk-a");
    simpleBank(a, "BT_LK");
    long id = call(admin, a).path("id").asLong();
    var started = read(token, post("/api/board/tests/{id}/start", id));
    assertEquals(Set.of("id", "status", "startedAt", "endsAt", "pausedAt", "now", "durationSeconds", "items", "answers", "revision", "format", "contentLocale"), fields(started)); assertEquals(0, started.path("revision").asInt());
    assertEquals("ru", started.path("contentLocale").asText());
    assertEquals(List.of("parsons", "fix", "code"), started.path("items").findValuesAsText("kind"));
    assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "before", "after", "lines", "extraLines"), fields(started.path("items").get(0)));
    assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "program"), fields(started.path("items").get(1)));
    assertEquals(Set.of("kind", "itemKey", "title", "statement", "language", "starterCode"), fields(started.path("items").get(2)));
    assertEquals(Set.of("parsons", "fix", "code"), fields(started.path("answers")));
    String text = mvc.perform(get("/api/board/current").cookie(cookie(token))).andReturn().getResponse().getContentAsString();
    assertEquals(started.path("items"), json.readTree(text).path("test").path("items"));
    for (String leak : List.of("solution", "extraLineId", "bugDescription", "b равно 3", "taskId", "externalKey", "results", "assessment", "suggestedGrade", "ruleGrade", "reference", "score"))
      assertFalse(text.contains(leak), "the student view leaks " + leak);
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\"}"));
    var after = read(token, get("/api/board/current"));
    assertTrue(after.path("test").isNull() && after.path("call").isNull(), "nothing after the finish");
    expect(token, post("/api/board/tests/{id}/start", id), status().isBadRequest(), "BOARD_TEST_FINISHED");
  }

  // ---------------------------------------------------------------- teacher

  @Test void theSuggestionPrefersPresentStudentsNotAskedTheLongest() throws Exception {
    String admin = login("admin", "admin-pass");
    long never1 = studentRow("rt-a", "Арсен", "R-1"), never2 = studentRow("rt-b", "Белла", "R-1"), tenDays = studentRow("rt-c", "Вадим", "R-1"),
        yesterday = studentRow("rt-d", "Гуля", "R-1"), today = studentRow("rt-e", "Дима", "R-1"), absent = studentRow("rt-f", "Ева", "R-1"), volunteer = studentRow("rt-g", "Жора", "R-1");
    db.update("update users set session_participant=0 where id=?", volunteer);
    for (long u : List.of(never1, never2, tenDays, yesterday, today, volunteer)) presentLesson(u);
    finishedTest(tenDays, "R-1", START.minus(Duration.ofDays(10)), "4");
    finishedTest(yesterday, "R-1", START.minus(Duration.ofDays(1)), null);
    finishedTest(today, "R-1", START.minus(Duration.ofHours(1)), "5");
    finishedTest(today, "R-1", START.minus(Duration.ofDays(3)), "3");
    var board = read(admin, get("/api/admin/board").param("group", "R-1").param("language", "JAVA"));
    assertEquals(List.of("rt-a", "rt-b", "rt-c", "rt-d", "rt-e", "rt-f", "rt-g"), board.path("members").findValuesAsText("login"));
    var e = member(board, "rt-e");
    assertEquals(Set.of("userId", "login", "displayName", "present", "lastTestAt", "tests", "lastGrade", "lag", "status", "farthest", "attestation"), fields(e));
    assertTrue(e.path("lag").isNull() && e.path("status").isNull() && e.path("farthest").isNull(), "no session date, nothing closed");
    assertTrue(e.path("present").asBoolean()); assertEquals(2, e.path("tests").asInt()); assertEquals("5", e.path("lastGrade").asText());
    assertEquals(START.minus(Duration.ofHours(1)).toString(), e.path("lastTestAt").asText());
    assertFalse(member(board, "rt-f").path("present").asBoolean()); assertTrue(member(board, "rt-a").path("lastTestAt").isNull());
    assertTrue(member(board, "rt-d").path("lastGrade").isNull());
    long suggested = board.path("suggested").asLong();
    assertTrue(Set.of(never1, never2, tenDays).contains(suggested), "present, the three oldest; got " + suggested);
    assertEquals(suggested, read(admin, get("/api/admin/board").param("group", "R-1").param("language", "JAVA")).path("suggested").asLong(), "stable between polls");

    // A called student is not suggested; the call is in the active panel with its kinds.
    call(admin, never1); call(admin, never2); call(admin, tenDays, List.of("code"));
    var after = read(admin, get("/api/admin/board").param("group", "R-1").param("language", "JAVA"));
    assertTrue(Set.of(yesterday, today).contains(after.path("suggested").asLong()), "yesterday and today remain: " + after.path("suggested"));
    assertTrue(after.path("active").findValuesAsText("status").containsAll(List.of("CALLED", "FINISHED")));
    assertEquals(3, after.path("active").findValuesAsText("status").stream().filter("CALLED"::equals).count());
    assertEquals(List.of("code"), texts(after.path("active").get(0).path("kinds"))); assertEquals(180, after.path("active").get(0).path("durationSeconds").asInt());
    // Nobody present: everyone taking the session.
    db.update("update lessons set finished_at=?,last_activity_at=?,started_at=? where user_id in (?,?,?,?,?,?)", "2041-02-01 00:00:00", "2041-02-01T00:00:00Z", "2041-02-01 00:00:00", never1, never2, tenDays, yesterday, today, volunteer);
    db.update("update board_tests set status='CANCELLED' where status='CALLED'");
    long nobody = read(admin, get("/api/admin/board").param("group", "R-1").param("language", "JAVA")).path("suggested").asLong();
    assertTrue(Set.of(never1, never2, absent).contains(nobody), "never tested, absent included; got " + nobody);
    expect(admin, get("/api/admin/board").param("group", "Нет такой"), status().isNotFound(), "GROUP_NOT_FOUND");
  }

  @Test void theJournalDeletionAndAdminOnlyAccess() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("jr-a", "Яна", "J-9"); long a = studentId("jr-a"); long b = studentRow("jr-b", "Артур", "J-9");
    simpleBank(a, "BT_JR");
    long first = startTest(admin, token, a).path("id").asLong();
    read(token, post("/api/board/tests/{id}/finish", first).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\"}"));
    read(admin, patch("/api/admin/board/tests/{id}", first).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"3\"}"));
    now = now.plus(Duration.ofDays(2));
    long second = startTest(admin, token, a).path("id").asLong();
    read(admin, post("/api/admin/board/tests/{id}/finish", second));
    now = now.plusSeconds(60);
    long cancelled = call(admin, a).path("id").asLong(); read(admin, post("/api/admin/board/tests/{id}/cancel", cancelled));
    var journal = read(admin, get("/api/admin/board/journal").param("group", "J-9").param("language", "JAVA"));
    assertEquals(List.of(cancelled, second, first), journal.path("tests").findValues("id").stream().map(JsonNode::asLong).toList(), "newest first");
    assertEquals(Set.of("id", "userId", "displayName", "calledAt", "status", "finalGrade", "suggestedGrade", "format"), fields(journal.path("tests").get(0)));
    assertEquals(List.of("Артур", "Яна"), journal.path("students").findValuesAsText("displayName"));
    var yana = journal.path("students").get(1);
    assertEquals(2, yana.path("grades").size(), "finished tests only");
    assertEquals("3", yana.path("grades").get(0).asText(), "oldest first"); assertTrue(yana.path("grades").get(1).isNull(), "not graded yet");
    assertEquals(START.plus(Duration.ofDays(2)).toString(), yana.path("lastTestAt").asText());
    assertEquals(0, journal.path("students").get(0).path("grades").size());

    // Admin-only, both ways.
    for (var request : List.<MockHttpServletRequestBuilder>of(get("/api/admin/board").param("group", "J-9"), get("/api/admin/board/journal").param("group", "J-9"),
        get("/api/admin/board/tests/{id}", first), post("/api/admin/board/tests/{id}/cancel", first), post("/api/admin/board/tests/{id}/recall", first),
        post("/api/admin/board/tests/{id}/extend", first).contentType(MediaType.APPLICATION_JSON).content("{}"), post("/api/admin/board/tests/{id}/finish", first),
        post("/api/admin/board/tests/{id}/assess", first), delete("/api/admin/board/tests/{id}", first),
        patch("/api/admin/board/tests/{id}", first).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"5\"}"),
        post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + a + "}")))
      expect(token, request, status().isBadRequest(), "FORBIDDEN");
    for (var request : List.<MockHttpServletRequestBuilder>of(get("/api/board/current"), get("/api/board/grades"), post("/api/board/tests/{id}/start", first),
        put("/api/board/tests/{id}/answers", first).contentType(MediaType.APPLICATION_JSON).content("{}"), post("/api/board/tests/{id}/finish", first).contentType(MediaType.APPLICATION_JSON).content("{}")))
      expect(admin, request, status().isBadRequest(), "FORBIDDEN");
    assertEquals("3", adminTest(admin, first).path("finalGrade").asText());

    assertTrue(read(admin, delete("/api/admin/board/tests/{id}", cancelled)).path("deleted").asBoolean());
    expect(admin, get("/api/admin/board/tests/{id}", cancelled), status().isNotFound(), "BOARD_TEST_NOT_FOUND");
    // Deleting a student deletes their tests.
    mvc.perform(delete("/api/admin/students/{id}", a).cookie(cookie(admin)).contentType(MediaType.APPLICATION_JSON).content("{\"confirmLogin\":\"jr-a\"}")).andExpect(status().isOk());
    assertEquals(0, count("select count(*) from board_tests where user_id=?", a));
    assertEquals(1, read(admin, get("/api/admin/board/journal").param("group", "J-9").param("language", "JAVA")).path("students").size());
    assertTrue(b > 0);
  }

  // ---------------------------------------------------------------- board station, editing a call, replacing an item

  @Test void theBoardStationStartsTheTestWithoutSigningInAndOnlyItTouchesIt() throws Exception {
    db.update("update app_settings set value='false' where key='board_student_start'");
    String admin = login("admin", "admin-pass");
    String token = createStudent("st-a", "Стас", "B-ST"), other = createStudent("st-b", "Света", "B-ST");
    long a = studentId("st-a"), b = studentId("st-b");
    simpleBank(a, "BT_ST"); simpleBank(b, "BT_ST2");
    // The teacher makes a tab of the classroom PC a station: the token comes in the answer, no cookie stays in the browser.
    var created = mvc.perform(post("/api/admin/board/stations").cookie(cookie(admin))).andExpect(status().isOk()).andReturn().getResponse();
    assertEquals(0, created.getCookies().length, "nothing outlives the tab");
    var body = json.readTree(created.getContentAsString());
    String station = body.path("token").asText(); long stationId = body.path("id").asLong();
    assertEquals("Компьютер у доски", body.path("name").asText());
    String second = stationToken(admin);
    expect(token, post("/api/admin/board/stations"), status().isBadRequest(), "FORBIDDEN");
    // Without the station token /api/station is 401, a user's session does not count.
    mvc.perform(get("/api/station/current")).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/station/current").cookie(cookie(admin))).andExpect(status().isUnauthorized());
    mvc.perform(get("/api/station/current").header("X-Board-Station", "not-a-station")).andExpect(status().isUnauthorized());

    long id = call(admin, a).path("id").asLong();
    // The student's own account cannot start it while the setting is off.
    assertFalse(read(token, get("/api/board/current")).path("call").path("canStart").asBoolean());
    expect(token, post("/api/board/tests/{id}/start", id), status().isBadRequest(), "BOARD_START_AT_STATION");
    var waiting = station(station, get("/api/station/current"));
    assertEquals(stationId, waiting.path("station").path("id").asLong()); assertEquals("Компьютер у доски", waiting.path("station").path("name").asText()); assertTrue(waiting.path("test").isNull());
    var listed = callOf(waiting, id);
    assertEquals(id, listed.path("id").asLong()); assertEquals("Стас", listed.path("displayName").asText()); assertEquals("B-ST", listed.path("group").asText());
    assertEquals("JAVA", listed.path("language").asText()); assertEquals(420, listed.path("durationSeconds").asInt()); assertTrue(listed.path("canStart").asBoolean());
    assertEquals(Set.of("id", "displayName", "group", "language", "kinds", "durationSeconds", "calledAt", "expiresAt", "canStart", "format"), fields(listed));
    assertEquals(START.toString(), db.queryForObject("select last_seen_at from board_stations where id=?", String.class, stationId));

    var test = station(station, post("/api/station/tests/{id}/start", id));
    assertEquals("STARTED", test.path("status").asText()); assertEquals("Стас", test.path("displayName").asText()); assertEquals(0, test.path("revision").asInt());
    assertEquals(3, test.path("items").size()); assertTrue(test.path("items").get(0).path("solution").isMissingNode(), "the student's view");
    assertEquals(test.path("items"), station(station, post("/api/station/tests/{id}/start", id)).path("items"), "starting again returns the same test");
    assertEquals(id, station(station, get("/api/station/current")).path("test").path("id").asLong());
    var adminView = adminTest(admin, id);
    assertEquals(stationId, adminView.path("stationId").asLong()); assertEquals("Компьютер у доски", adminView.path("stationName").asText());
    // The student's own browser sees it elsewhere and cannot touch it, not even with the station's device token; his start returns that view.
    assertTrue(read(token, get("/api/board/current").header("X-Board-Device", "own-pc")).path("test").path("elsewhere").asBoolean());
    assertTrue(read(token, post("/api/board/tests/{id}/start", id).header("X-Board-Device", "own-pc")).path("elsewhere").asBoolean());
    expect(token, put("/api/board/tests/{id}/answers", id).header("X-Board-Device", "own-pc").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    expect(token, put("/api/board/tests/{id}/answers", id).header("X-Board-Device", "station:" + stationId).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"\"}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    expect(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{}"), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    // Another station neither sees nor touches it.
    assertTrue(station(second, get("/api/station/current")).path("test").isNull());
    stationExpect(second, put("/api/station/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"), status().isNotFound(), "BOARD_TEST_NOT_FOUND");
    stationExpect(second, post("/api/station/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{}"), status().isNotFound(), "BOARD_TEST_NOT_FOUND");
    stationExpect(second, post("/api/station/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"), status().isNotFound(), "BOARD_TEST_NOT_FOUND");
    stationExpect(second, post("/api/station/tests/{id}/start", id), status().isBadRequest(), "BOARD_TEST_ELSEWHERE");
    // One test at a time per station.
    long other1 = call(admin, b).path("id").asLong();
    stationExpect(station, post("/api/station/tests/{id}/start", other1), status().isBadRequest(), "BOARD_STATION_BUSY");
    assertEquals("CALLED", adminTest(admin, other1).path("status").asText());

    station(station, put("/api/station/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"SOLVED\"}"));
    assertEquals("printed\n", station(station, post("/api/station/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"fix\",\"code\":\"RIGHT fixed\"}")).path("console").path("stdout").asText());
    assertTrue(station(station, post("/api/station/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\"}")).path("finished").asBoolean());
    var view = checked(admin, id);
    assertEquals("FINISHED", view.path("status").asText()); assertEquals("RIGHT", view.path("answers").path("code").asText()); assertEquals("RIGHT fixed", view.path("answers").path("fix").asText());
    assertEquals("fix", view.path("runs").get(0).path("item").asText());
    var back = station(station, get("/api/station/current"));
    assertTrue(back.path("test").isNull(), "back to waiting"); assertEquals("Света", callOf(back, other1).path("displayName").asText());
    assertTrue(read(token, get("/api/board/current").header("X-Board-Device", "own-pc")).path("test").isNull());
    assertEquals("STARTED", station(station, post("/api/station/tests/{id}/start", other1)).path("status").asText(), "free again");

    // The setting: the student starts from his own account again.
    expect(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"studentStart\":\"yes\"}"), status().isBadRequest(), "INVALID_SETTINGS");
    assertTrue(read(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"studentStart\":true}")).path("studentStart").asBoolean());
    assertTrue(read(admin, get("/api/admin/board/settings")).path("studentStart").asBoolean());
    assertTrue(read(admin, get("/api/admin/board").param("group", "B-ST").param("language", "JAVA")).path("settings").path("studentStart").asBoolean());
    long own = call(admin, a).path("id").asLong();
    assertTrue(read(token, get("/api/board/current")).path("call").path("canStart").asBoolean());
    var ownTest = read(token, post("/api/board/tests/{id}/start", own).header("X-Board-Device", "own-pc"));
    assertEquals("STARTED", ownTest.path("status").asText());
    assertTrue(adminTest(admin, own).path("stationId").isNull()); assertTrue(adminTest(admin, own).path("stationName").isNull());
    assertFalse(station(station, get("/api/station/current")).path("calls").findValuesAsText("id").contains(String.valueOf(own)), "a started test is no call");
    stationExpect(station, put("/api/station/tests/{id}/answers", own).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"x\"}"), status().isNotFound(), "BOARD_TEST_NOT_FOUND");

    // Revoked by the teacher; this browser leaves station mode itself.
    assertEquals(2, read(admin, get("/api/admin/board/stations")).path("stations").size());
    assertTrue(read(admin, delete("/api/admin/board/stations/{id}", db.queryForObject("select max(id) from board_stations", Long.class))).path("revoked").asBoolean());
    mvc.perform(get("/api/station/current").header("X-Board-Station", second)).andExpect(status().isUnauthorized());
    mvc.perform(delete("/api/station").header("X-Board-Station", station)).andExpect(status().isNoContent());
    mvc.perform(get("/api/station/current").header("X-Board-Station", station)).andExpect(status().isUnauthorized());
    assertEquals(0, read(admin, get("/api/admin/board/stations")).path("stations").size());
    expect(admin, delete("/api/admin/board/stations/{id}", 987654), status().isNotFound(), "BOARD_STATION_NOT_FOUND");
    assertEquals(0, db.queryForObject("select count(*) from board_stations", Integer.class), "a station leaves no row");
    assertEquals("Компьютер у доски", adminTest(admin, id).path("stationName").asText(), "a finished test keeps the mark");
    assertTrue(adminTest(admin, id).path("stationId").isNull());
  }

  @Test void aStationLivesWhileItsTabKeepsAsking() throws Exception {
    String admin = login("admin", "admin-pass");
    String station = stationToken(admin);
    assertEquals(1, read(admin, get("/api/admin/board/stations")).path("stations").size());
    // The tab is closed: it drops off the list in minutes, and the row goes after an hour.
    now = now.plus(Duration.ofMinutes(4));
    assertEquals(0, read(admin, get("/api/admin/board/stations")).path("stations").size());
    assertEquals(1, db.queryForObject("select count(*) from board_stations", Integer.class));
    // A short loss of the network: the same tab goes on and is back on the list.
    station(station, get("/api/station/current"));
    assertEquals(1, read(admin, get("/api/admin/board/stations")).path("stations").size());
    now = now.plus(Duration.ofMinutes(61));
    mvc.perform(get("/api/station/current").header("X-Board-Station", station)).andExpect(status().isUnauthorized());
    assertEquals(0, read(admin, get("/api/admin/board/stations")).path("stations").size());
    assertEquals(0, db.queryForObject("select count(*) from board_stations", Integer.class), "nothing to delete by hand");
  }

  @Test void theTeacherEditsACallUntilItStartsAndAnEditDuringTheStartIsNotLost() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("ed-a", "Эдуард", "B-ED"); long a = studentId("ed-a");
    simpleBank(a, "BT_ED");
    var called = call(admin, a, List.of("code")); long id = called.path("id").asLong();
    var edited = read(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"code\",\"parsons\"]}"));
    assertEquals(List.of("parsons", "code"), texts(edited.path("kinds"))); assertEquals(300, edited.path("durationSeconds").asInt());
    assertEquals(called.path("expiresAt"), edited.path("expiresAt"), "the expiry stays"); assertEquals("RANGE", edited.path("source").asText());
    expect(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[]}"), status().isBadRequest(), "INVALID_KINDS");
    assertEquals("RANGE", read(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"source\":\"PACE\"}")).path("source").asText(), "an older client's source is ignored");
    expect(token, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"code\"]}"), status().isBadRequest(), "FORBIDDEN");
    // An expired call can be edited too; it stays expired until «Продлить».
    now = START.plus(Duration.ofMinutes(6));
    var expired = read(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"fix\"]}"));
    assertEquals("EXPIRED", expired.path("status").asText()); assertEquals(120, expired.path("durationSeconds").asInt());
    read(admin, post("/api/admin/board/tests/{id}/extend", id).contentType(MediaType.APPLICATION_JSON).content("{\"seconds\":120}"));
    // The teacher edits the call while the start is choosing the items: the start chooses again with the edit.
    duringStart = () -> db.update("update board_tests set kinds='[\"code\"]',duration_seconds=180 where id=?", id);
    var started = read(token, post("/api/board/tests/{id}/start", id));
    assertEquals(List.of("code"), started.path("items").findValuesAsText("kind"), "the edit made during the start wins");
    assertEquals(now.plusSeconds(180).toString(), started.path("endsAt").asText());
    assertEquals(List.of("code"), texts(adminTest(admin, id).path("kinds")));
    expect(admin, patch("/api/admin/board/tests/{id}/call", id).contentType(MediaType.APPLICATION_JSON).content("{\"kinds\":[\"code\"]}"), status().isBadRequest(), "BOARD_CALL_NOT_EDITABLE");
  }

  @Test void changedTestCannotBeFinishedFromAnOldScreenAndLegacyClientStillWorks() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-finish", "Аня", "B-RACE-F"); long user = studentId("race-finish");
    simpleBank(user, "BT_RACE_F");
    codeTask("BT_RACE_F", 1, "CURATED", "curated:bt_race_f-extra:1");
    long id = startTest(admin, token, user, List.of("code")).path("id").asLong();
    read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_RACE_F\",\"kind\":\"code\"}"));
    expect(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":0,\"code\":\"old\"}"), status().isBadRequest(), "BOARD_TEST_CHANGED");
    assertEquals("STARTED", adminTest(admin, id).path("status").asText());
    expect(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"legacy\"}"), status().isBadRequest(), "BOARD_TEST_CHANGED");
    expect(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":\"1\"}"), status().isBadRequest(), "BOARD_TEST_CHANGED");
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"code\":\"current\"}"));
    assertEquals("FINISHED", adminTest(admin, id).path("status").asText());
  }

  @Test void addingAfterDeadlineIsRejectedEvenDuringGrace() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-deadline", "Аня", "B-RACE-D"); long user = studentId("race-deadline");
    simpleBank(user, "BT_RACE_D");
    codeTask("BT_RACE_D", 1, "CURATED", "curated:bt_race_d-extra:1");
    var started = startTest(admin, token, user, List.of("code")); long id = started.path("id").asLong();
    now = Instant.parse(started.path("endsAt").asText());
    expect(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_RACE_D\",\"kind\":\"code\"}"), status().isBadRequest(), "BOARD_TEST_NOT_RUNNING");
    assertEquals(1, adminTest(admin, id).path("items").size());
  }

  @Test void pausedTestCanReceiveItemsAfterItsOriginalDeadline() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-paused", "Аня", "B-RACE-A"); long user = studentId("race-paused");
    simpleBank(user, "BT_RACE_A");
    codeTask("BT_RACE_A", 1, "CURATED", "curated:bt_race_a-extra:1");
    var started = startTest(admin, token, user, List.of("code")); long id = started.path("id").asLong();
    read(admin, post("/api/admin/board/tests/{id}/pause", id));
    now = Instant.parse(started.path("endsAt").asText()).plusSeconds(60);
    var added = read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_RACE_A\",\"kind\":\"code\"}"));
    assertEquals(2, added.path("items").size());
  }

  @Test void legacyClientCanFinishAnUnchangedTest() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-legacy", "Аня", "B-RACE-L"); long user = studentId("race-legacy");
    simpleBank(user, "BT_RACE_L");
    long id = startTest(admin, token, user, List.of("code")).path("id").asLong();
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"legacy\"}"));
    assertEquals("FINISHED", adminTest(admin, id).path("status").asText());
  }

  @Test void deadlineChangedWhileChoosingPreventsAdding() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-shortened", "Аня", "B-RACE-S"); long user = studentId("race-shortened");
    simpleBank(user, "BT_RACE_S");
    codeTask("BT_RACE_S", 1, "CURATED", "curated:bt_race_s-extra:1");
    long id = startTest(admin, token, user, List.of("code")).path("id").asLong();
    var calls = new java.util.concurrent.atomic.AtomicInteger();
    when(clock.instant()).thenAnswer(call -> {
      if (calls.incrementAndGet() == 3) db.update("update board_tests set ends_at=? where id=?", START.minusSeconds(1).toString(), id);
      return START;
    });
    expect(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_RACE_S\",\"kind\":\"code\"}"), status().isBadRequest(), "BOARD_TEST_NOT_RUNNING");
    assertEquals(1, adminTest(admin, id).path("items").size());
  }

  @Test void runIsNotRecordedWhenItsItemIsReplacedDuringExecution() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-replace", "Аня", "B-RACE-P"); long user = studentId("race-replace");
    simpleBank(user, "BT_RACE_P");
    codeTask("BT_RACE_P", 1, "CURATED", "curated:bt_race_p-extra:1");
    long id = startTest(admin, token, user, List.of("code")).path("id").asLong();
    when(runner.console(any(Language.class), anyString(), anyString())).thenAnswer(call -> {
      try { read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "code")); }
      catch (Exception e) { throw new RuntimeException(e); }
      return new PistonCodeRunner.Console("OK", "printed\n", null, false);
    });
    read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"old run\",\"revision\":0}"));
    var after = adminTest(admin, id);
    assertNotEquals("old run", after.path("answers").path("code").asText());
    assertEquals(0, after.path("runs").size());
  }

  @Test void runIsRecordedWhenAnotherItemIsAddedDuringExecution() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("race-run", "Аня", "B-RACE-R"); long user = studentId("race-run");
    simpleBank(user, "BT_RACE_R");
    codeTask("BT_RACE_R", 1, "CURATED", "curated:bt_race_r-extra:1");
    long id = startTest(admin, token, user, List.of("code")).path("id").asLong();
    when(runner.console(any(Language.class), anyString(), anyString())).thenAnswer(call -> {
      try { read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_RACE_R\",\"kind\":\"code\"}")); }
      catch (Exception e) { throw new RuntimeException(e); }
      return new PistonCodeRunner.Console("OK", "printed\n", null, false);
    });
    read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"run it\",\"revision\":0}"));
    var after = adminTest(admin, id);
    assertEquals("run it", after.path("answers").path("code").asText());
    assertEquals("run it", after.path("runs").get(0).path("code").asText());
  }

  @Test void teacherAddsRepeatedKindAndAnswersRemainIndependent() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("add-a", "Аня", "B-ADD"); long user = studentId("add-a");
    simpleBank(user, "BT_ADD");
    codeTask("BT_ADD", 1, "CURATED", "curated:bt_add-extra:1");
    codeTask("BT_ADD", 1, "CURATED", "curated:bt_add-replace:1");
    var started = startTest(admin, token, user, List.of("code")); long id = started.path("id").asLong();
    var added = read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"code\"}"));
    assertEquals("BT_ADD", added.path("items").get(1).path("skillCode").asText());
    String key = added.path("items").get(1).path("itemKey").asText();
    assertEquals("code_1", key);
    assertEquals(started.path("endsAt"), added.path("endsAt"));
    var view = read(token, get("/api/board/current")).path("test");
    assertEquals("code", view.path("items").get(0).path("itemKey").asText());
    assertEquals(key, view.path("items").get(1).path("itemKey").asText());
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"first\",\"code_1\":\"second\"}"));
    assertEquals("first", adminTest(admin, id).path("answers").path("code").asText());
    assertEquals("second", adminTest(admin, id).path("answers").path(key).asText());
    var replaced = read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, key));
    assertEquals(key, replaced.path("items").get(1).path("itemKey").asText());
    assertEquals("first", replaced.path("answers").path("code").asText());
    assertNotEquals("second", replaced.path("answers").path(key).asText());
    expect(token, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"topic\":\"BT_ADD\",\"kind\":\"code\"}"), status().isBadRequest(), "FORBIDDEN");
  }

  @Test void theTeacherRemovesAnItemOfARunningTest() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("rm-a", "Аня", "B-RM"); long user = studentId("rm-a");
    simpleBank(user, "BT_RM");
    codeTask("BT_RM", 1, "CURATED", "curated:bt_rm-extra:1");
    codeTask("BT_RM", 1, "CURATED", "curated:bt_rm-spare:1");
    var started = startTest(admin, token, user, List.of("code")); long id = started.path("id").asLong();
    var added = read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"code\"}"));
    long removedTask = added.path("items").get(1).path("taskId").asLong();
    int revision = read(token, get("/api/board/current")).path("test").path("revision").asInt();
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"first\",\"code_1\":\"second\",\"revision\":" + revision + "}"));
    var removed = read(admin, post("/api/admin/board/tests/{id}/items/{key}/remove", id, "code_1"));
    assertEquals(1, removed.path("items").size());
    assertEquals(added.path("items").get(0).path("taskId").asLong(), removed.path("items").get(0).path("taskId").asLong());
    assertEquals(started.path("endsAt"), removed.path("endsAt"), "the timer goes on");
    var view = read(token, get("/api/board/current")).path("test");
    assertEquals(1, view.path("items").size());
    assertEquals(revision + 1, view.path("revision").asInt());
    // The last item stays; an unknown or already removed key is refused.
    expect(admin, post("/api/admin/board/tests/{id}/items/{key}/remove", id, "code"), status().isBadRequest(), "BOARD_LAST_ITEM");
    expect(admin, post("/api/admin/board/tests/{id}/items/{key}/remove", id, "code_1"), status().isBadRequest(), "INVALID_ITEM");
    expect(token, post("/api/admin/board/tests/{id}/items/{key}/remove", id, "code"), status().isBadRequest(), "FORBIDDEN");
    // A new item takes a new key and never the removed task.
    var again = read(admin, post("/api/admin/board/tests/{id}/items", id).contentType(MediaType.APPLICATION_JSON).content("{\"kind\":\"code\"}"));
    assertEquals("code_2", again.path("items").get(1).path("itemKey").asText());
    assertNotEquals(removedTask, again.path("items").get(1).path("taskId").asLong());
    read(admin, post("/api/admin/board/tests/{id}/items/{key}/remove", id, "code_2"));
    // The student finishes: only the remaining item is checked.
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":" + (revision + 3) + "}"));
    var after = adminTest(admin, id);
    assertEquals("FINISHED", after.path("status").asText());
    assertEquals(1, after.path("items").size());
    assertEquals(1, after.path("results").size());
  }

  @Test void theTeacherReplacesAnItemOfARunningTestAndTheAnswerStartsOver() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("rp-a", "Рита", "B-RP"); long a = studentId("rp-a");
    simpleBank(a, "BT_RP");
    // Two variants of one story at difficulty 2 (the first choice), another story at difficulty 1.
    db.update("update tasks set difficulty=2 where external_key='curated:bt_rp:1'");
    long sameStory = codeTask("BT_RP", 2, "CURATED", "curated:bt_rp:2"), spare = codeTask("BT_RP", 1, "CURATED", "curated:bt_rp-spare:1");
    long storyOne = db.queryForObject("select id from tasks where external_key='curated:bt_rp:1'", Long.class);
    var test = startTest(admin, token, a, List.of("parsons", "code")); long id = test.path("id").asLong();
    long first = adminTest(admin, id).path("items").get(1).path("taskId").asLong();
    assertTrue(Set.of(storyOne, sameStory).contains(first));
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"draft\",\"parsons\":[\"l1\"]}"));
    now = now.plusSeconds(60);
    var replaced = read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "code"));
    var item = replaced.path("items").get(1);
    long second = item.path("taskId").asLong();
    assertNotEquals(first, second); assertEquals(List.of(first), longs(item.path("replacedTaskIds")));
    assertEquals(spare, second, "the other story of the topic; never the same story");
    assertEquals("starter " + second, replaced.path("answers").path("code").asText(), "the answer starts over");
    assertEquals(List.of("l1"), texts(replaced.path("answers").path("parsons")), "the other item keeps its answer");
    assertEquals(test.path("endsAt"), replaced.path("endsAt"), "the timer goes on");
    var seen = read(token, get("/api/board/current")).path("test");
    assertEquals(1, seen.path("revision").asInt()); assertEquals("starter " + second, seen.path("items").get(1).path("starterCode").asText());
    assertTrue(seen.path("items").get(1).path("replacedTaskIds").isMissingNode(), "the student's view has no task ids");
    // A save from a screen still showing revision 0 drops the old item's answer and keeps the others.
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":0,\"code\":\"old task\",\"parsons\":[\"l2\"]}"));
    var afterStale = adminTest(admin, id).path("answers");
    assertEquals("starter " + second, afterStale.path("code").asText(), "an answer for the replaced task is dropped");
    assertEquals(List.of("l2"), texts(afterStale.path("parsons")));
    read(token, put("/api/board/tests/{id}/answers", id).contentType(MediaType.APPLICATION_JSON).content("{\"revision\":1,\"code\":\"new task\"}"));
    assertEquals("new task", adminTest(admin, id).path("answers").path("code").asText());
    // Again: neither task held before comes back, nor the story of the first one.
    var again = read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "code")).path("items").get(1);
    assertEquals(List.of(first, second), longs(again.path("replacedTaskIds")));
    assertFalse(Set.of(storyOne, sameStory, spare).contains(again.path("taskId").asLong()), "another topic: this one has nothing left");
    assertEquals(2, read(token, get("/api/board/current")).path("test").path("revision").asInt());
    expect(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "fix"), status().isBadRequest(), "INVALID_ITEM");
    expect(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "output"), status().isBadRequest(), "INVALID_ITEM");
    expect(token, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "code"), status().isBadRequest(), "FORBIDDEN");
    finishNow(admin, id);
    expect(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", id, "code"), status().isBadRequest(), "BOARD_TEST_NOT_RUNNING");
    expect(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", call(admin, a).path("id").asLong(), "code"), status().isBadRequest(), "BOARD_TEST_NOT_RUNNING");
  }

  // ---------------------------------------------------------------- helpers

  // ---------------------------------------------------------------- attestation

  @Test void attestationThresholdsUsePointsInsteadOfTheLegacyVerdict() {
    var failed = List.of(result("code", false));
    for (var entry : Map.of(0, 2, 19, 2, 20, 3, 59, 3, 60, 4, 84, 4, 85, 5, 100, 5).entrySet()) {
      var assessment = Map.of("status", "DONE", "attestationPoints", entry.getKey());
      assertEquals(entry.getValue(), BoardTests.grade(failed, assessment));
    }
  }

  @Test void attestationExecutionCapsBrokenProgramsAndPreservesPassedChecks() {
    var criteria = BoardAssessment.CRITERION_MAX.entrySet().stream()
        .map(e -> new BoardAssessment.Criterion(e.getKey(), e.getValue(), "Подробности")).toList();
    var review = new BoardAssessment("Разбор", List.of(), List.of(), null, criteria);
    var broken = BoardTests.attestationReview(review, Map.of("passed", false, "console", Map.of("status", "RUNTIME_ERROR")));
    assertEquals(84, broken.get("attestationPoints"));
    var low = criteria.stream().map(c -> new BoardAssessment.Criterion(c.key(), 0, c.explanation())).toList();
    var passed = BoardTests.attestationReview(new BoardAssessment("Разбор", List.of(), List.of(), null, low), result("code", true));
    assertEquals(100, passed.get("attestationPoints"));
  }

  @Test void attestationRubricSurvivesReloadAndReassessmentKeepsTeacherGrade() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("rubric-a", "Студент", "AT-RUBRIC");
    long student = studentId("rubric-a");
    String topic = skill("BT_RUBRIC", 99);
    attestationTask(topic, "attest:rubric-test", "reference");
    long id = callAttestation(admin, student, 30).path("id").asLong();
    read(token, post("/api/board/tests/{id}/start", id));
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"unfinished\"}"));
    assertTrue(checked(admin, id).path("suggestedGrade").isNull());
    read(admin, patch("/api/admin/board/tests/{id}", id).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"3\"}"));
    when(generator.available()).thenReturn(true);
    when(generator.assessBoardTest(eq(student), any())).thenReturn(new BoardAssessment("Есть основа алгоритма.",
        List.of(new BoardAssessment.Item("code", "неверно", "Не хватает вывода")), List.of(), null, List.of(
            new BoardAssessment.Criterion("understanding", 15, "Понял условие"),
            new BoardAssessment.Criterion("constructs", 20, "Создал классы"),
            new BoardAssessment.Criterion("algorithm", 15, "Начал цикл"),
            new BoardAssessment.Criterion("completeness", 10, "Нет отчёта"),
            new BoardAssessment.Criterion("execution", 0, "Ошибка запуска"))));
    read(admin, post("/api/admin/board/tests/{id}/assess", id));
    var view = assessed(admin, id);
    assertEquals("4", view.path("suggestedGrade").asText());
    assertEquals("3", view.path("finalGrade").asText());
    assertEquals(60, view.at("/score/points").asInt());
    assertEquals(100, view.at("/score/max").asInt());
    assertEquals(5, view.at("/assessment/criteria").size());
    assertEquals("частично верно", view.at("/assessment/items/0/verdict").asText());
    verify(generator).assessBoardTest(eq(student), argThat(r -> r.attestationSeconds() == 1800));
  }

  @Test void theTeacherAcceptsARejectedItemAndTheSuggestedGradeFollows() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("accept-a", "Полина", "B-ACC"); long a = studentId("accept-a");
    simpleBank(a, "BT_ACC");
    long id = startTest(admin, token, a).path("id").asLong();
    expect(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "fix"), status().isBadRequest(), "BOARD_TEST_NOT_CHECKED");
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"RIGHT\",\"fix\":\"nope\"}"));
    assertEquals("3", adminTest(admin, id).path("suggestedGrade").asText());
    expect(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "code"), status().isBadRequest(), "BOARD_ITEM_PASSED");
    expect(token, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "fix"), status().isBadRequest(), "FORBIDDEN");
    var accepted = read(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "fix"));
    assertEquals(1, accepted.path("acceptedItems").size()); assertEquals("fix", accepted.path("acceptedItems").get(0).asText());
    assertFalse(accepted.path("results").get(1).path("passed").asBoolean(), "the check itself stays as it was");
    assertEquals(5, accepted.path("score").path("points").asDouble()); assertEquals("4", accepted.path("suggestedGrade").asText());
    assertEquals("4", adminTest(admin, id).path("suggestedGrade").asText(), "stored");
    var back = read(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "fix").contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":false}"));
    assertEquals(0, back.path("acceptedItems").size()); assertEquals("3", back.path("suggestedGrade").asText());
  }

  @Test void anAcceptedAttestationCountsAsAFullSolution() throws Exception {
    String admin = login("admin", "admin-pass");
    String token = createStudent("accept-at", "Студент", "AT-ACC");
    long student = studentId("accept-at");
    String topic = skill("BT_ACC_AT", 99);
    attestationTask(topic, "attest:accept-test", "reference");
    long id = callAttestation(admin, student, 30).path("id").asLong();
    read(token, post("/api/board/tests/{id}/start", id));
    read(token, post("/api/board/tests/{id}/finish", id).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"unfinished\"}"));
    assertTrue(checked(admin, id).path("suggestedGrade").isNull());
    when(generator.available()).thenReturn(true);
    when(generator.assessBoardTest(eq(student), any())).thenReturn(new BoardAssessment("Есть основа алгоритма.",
        List.of(new BoardAssessment.Item("code", "неверно", "Не хватает вывода")), List.of(), null, List.of(
            new BoardAssessment.Criterion("understanding", 15, "Понял условие"),
            new BoardAssessment.Criterion("constructs", 20, "Создал классы"),
            new BoardAssessment.Criterion("algorithm", 15, "Начал цикл"),
            new BoardAssessment.Criterion("completeness", 10, "Нет отчёта"),
            new BoardAssessment.Criterion("execution", 0, "Ошибка запуска"))));
    read(admin, post("/api/admin/board/tests/{id}/assess", id));
    assertEquals("4", assessed(admin, id).path("suggestedGrade").asText());
    var view = read(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "code"));
    assertEquals(100, view.at("/score/points").asInt()); assertEquals("5", view.path("suggestedGrade").asText());
    assertEquals(60, view.at("/assessment/attestationPoints").asInt(), "the LLM's report stays as it was");
    var back = read(admin, post("/api/admin/board/tests/{id}/items/{key}/accept", id, "code").contentType(MediaType.APPLICATION_JSON).content("{\"accepted\":false}"));
    assertEquals(60, back.at("/score/points").asInt()); assertEquals("4", back.path("suggestedGrade").asText());
  }

  @Test void anAttestationGivesStudentsCalledTogetherDifferentStoriesOfThePoolAndClosesTheirLessons() throws Exception {
    String admin = login("admin", "admin-pass");
    db.update("update app_settings set value='false' where key='board_student_start'"); // an attestation starts at the own computer anyway
    db.update("update tasks set active=0 where mode='ATTESTATION'");
    String tokenA = createStudent("at-a", "Аслан", "AT-1"), tokenB = createStudent("at-b", "Белла", "AT-1"); long a = studentId("at-a"), b = studentId("at-b");
    String near = skill("BT_AT_NEAR", 99), far = skill("BT_AT_FAR", 99); // the end of the course: every construct topic is before them
    String reference = "public class Solution {\n    public static void main(String[] args) {\n        for (int i = 0; i < 3; i++) {\n            if (i > 0) System.out.println(i);\n        }\n    }\n}\n";
    long far1 = attestationTask(far, "attest:at-far-1", reference), far2 = attestationTask(far, "attest:at-far-2", reference), near1 = attestationTask(near, "attest:at-near-1", reference);
    // The call: fifteen minutes by default, kinds ignored; the student may start it at his own computer.
    var called = callAttestation(admin, a, null);
    assertEquals("ATTESTATION", called.path("format").asText()); assertEquals(List.of("code"), texts(called.path("kinds"))); assertEquals(900, called.path("durationSeconds").asInt());
    var call = read(tokenA, get("/api/board/current")).path("call");
    assertTrue(call.path("canStart").asBoolean()); assertEquals("ATTESTATION", call.path("format").asText());
    var testA = read(tokenA, post("/api/board/tests/{id}/start", called.path("id").asLong()));
    assertEquals(START.plusSeconds(900).toString(), testA.path("endsAt").asText()); assertEquals("ATTESTATION", testA.path("format").asText());
    assertEquals(List.of("code"), testA.path("items").findValuesAsText("kind"));
    assertFalse(testA.toString().contains("reference"), "the student never sees the reference");
    long idA = testA.path("id").asLong();
    long taskA = adminTest(admin, idA).path("items").get(0).path("taskId").asLong();
    assertTrue(Set.of(far1, far2).contains(taskA), "the task covering most of the plan (no plan: the whole course)");
    // Called together: another story — nobody else is solving it.
    long idB = read(tokenB, post("/api/board/tests/{id}/start", callAttestation(admin, b, 7).path("id").asLong())).path("id").asLong();
    var viewB = adminTest(admin, idB);
    long taskB = viewB.path("items").get(0).path("taskId").asLong();
    assertEquals(Set.of(far1, far2), Set.of(taskA, taskB)); assertEquals(420, viewB.path("durationSeconds").asInt());
    // Lessons, the console and the assistant are closed meanwhile; the board test's own console works.
    for (var request : List.of(post("/api/lessons/start").param("language", "JAVA"), get("/api/learning/next").param("language", "JAVA"),
        post("/api/run").param("language", "JAVA").contentType(MediaType.APPLICATION_JSON).content("{\"sourceCode\":\"x\"}"),
        post("/api/chat").param("language", "JAVA").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"?\"}"),
        post("/api/attempts").contentType(MediaType.APPLICATION_JSON).content("{\"taskId\":" + far1 + ",\"sourceCode\":\"x\"}")))
      expect(tokenA, request, status().isBadRequest(), "ATTESTATION_RUNNING");
    read(tokenA, post("/api/board/tests/{id}/run", idA).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"x\"}"));
    // The teacher sees what the task covers, its reference and which constructs the answer uses.
    String answer = "public class Solution {\n    public static void main(String[] args) {\n        for (int i = 0; i < 3; i++) System.out.println(i);\n    }\n}\n";
    read(tokenA, post("/api/board/tests/{id}/finish", idA).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("code", answer))));
    var viewA = adminTest(admin, idA); var item = viewA.path("items").get(0);
    var course = db.queryForList("select code from skills where language='JAVA' order by block_no,sort_order,code", String.class);
    assertTrue(item.path("attestation").asBoolean()); assertEquals(course.indexOf(far) + 1, item.path("covers").asInt()); assertEquals("Тема " + far, item.path("coversTitle").asText());
    assertTrue(item.path("planTopics").isNull()); assertEquals(reference, item.path("reference").asText());
    var coverage = new HashMap<String, JsonNode>(); for (var row : viewA.path("coverage")) coverage.put(row.path("construct").asText(), row);
    assertTrue(coverage.get("FOR").path("expected").asBoolean()); assertTrue(coverage.get("FOR").path("used").asBoolean());
    assertTrue(coverage.get("IF").path("expected").asBoolean()); assertFalse(coverage.get("IF").path("used").asBoolean());
    assertFalse(coverage.get("WHILE").path("expected").asBoolean());
    // Finished: the lessons are open again (whatever else the request needs).
    var after = mvc.perform(post("/api/run").param("language", "JAVA").cookie(cookie(tokenA)).contentType(MediaType.APPLICATION_JSON).content("{\"sourceCode\":\"x\"}")).andReturn().getResponse();
    assertFalse(after.getContentAsString().contains("ATTESTATION_RUNNING"), after.getContentAsString());
    // Again for A: a story he never had — the other far one is B's (running), so the nearer one; the replacement avoids both of his.
    long again = read(tokenA, post("/api/board/tests/{id}/start", callAttestation(admin, a, null).path("id").asLong())).path("id").asLong();
    assertEquals(near1, adminTest(admin, again).path("items").get(0).path("taskId").asLong());
    var replaced = read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", again, "code"));
    long other = replaced.path("items").get(0).path("taskId").asLong();
    assertNotEquals(near1, other); assertNotEquals(taskA, other, "a story he had comes only when nothing else is left");
    assertEquals(List.of(near1), longs(replaced.path("items").get(0).path("replacedTaskIds")));
    assertEquals(taskA, read(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", again, "code")).path("items").get(0).path("taskId").asLong(), "the last one left");
    expect(admin, post("/api/admin/board/tests/{id}/items/{kind}/replace", again, "code"), status().isBadRequest(), "NO_ATTESTATION_TASK");
    // The grade: a separate line for the student and in the journal; the board's rotation does not count attestations.
    read(admin, patch("/api/admin/board/tests/{id}", idA).contentType(MediaType.APPLICATION_JSON).content("{\"finalGrade\":\"4\"}"));
    var grades = read(tokenA, get("/api/board/grades").param("language", "JAVA")).path("grades");
    assertEquals("ATTESTATION", grades.get(0).path("format").asText()); assertEquals("4", grades.get(0).path("grade").asText());
    var journal = read(admin, get("/api/admin/board/journal").param("group", "AT-1").param("language", "JAVA"));
    for (var s : journal.path("students")) if (s.path("userId").asLong() == a) { assertEquals(0, s.path("grades").size()); assertEquals("4", s.path("attestations").get(0).asText()); }
    for (var t : journal.path("tests")) assertEquals("ATTESTATION", t.path("format").asText());
    var overview = read(admin, get("/api/admin/board").param("group", "AT-1").param("language", "JAVA"));
    var memberA = member(overview, "at-a");
    assertEquals(0, memberA.path("tests").asInt()); assertTrue(memberA.path("lastTestAt").isNull());
    assertEquals(again, memberA.path("attestation").path("testId").asLong(), "the latest attestation"); assertEquals("STARTED", memberA.path("attestation").path("status").asText());
    assertEquals(3, overview.path("attestation").path("tasks").asInt()); assertEquals(3, overview.path("attestation").path("total").asInt()); assertEquals(15, overview.path("attestation").path("minutes").asInt());
    db.update("update tasks set active=0 where mode='ATTESTATION'");
  }

  @ParameterizedTest
  @EnumSource(Language.class)
  void datedAttestationStartsAndCanBeReplacedWithAGroupPlan(Language language) throws Exception {
    String admin = login("admin", "admin-pass");
    String login = "dated-" + language.name().toLowerCase(Locale.ROOT);
    String token = createStudent(login, "Студент", "AT-DATED");
    long student = studentId(login);
    long lessonId = lesson(student, Instant.parse("2026-09-01T10:00:00Z"), true);
    db.update("update lessons set language=? where id=?", language.name(), lessonId);
    String prefix = language == Language.JAVA ? "attest:java-att40-" : "attest:py-att47-";
    db.update("update tasks set active=1 where mode='ATTESTATION' and external_key like ?", prefix + "%");
    db.update("insert or replace into app_settings(key,value) values ('session_date','2026-12-25'),('attestation_variant','2026-12-14')");
    try {
      String body = json.writeValueAsString(Map.of("userId", student, "language", language.name(), "format", "ATTESTATION"));
      long id = read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(body)).path("id").asLong();
      var started = read(token, post("/api/board/tests/{id}/start", id));
      assertEquals("STARTED", started.path("status").asText());
      var first = adminTest(admin, id).path("items").get(0);
      assertTrue(first.path("planTopics").isNumber());
      assertTrue(first.path("externalKey").asText().startsWith(prefix));
      var next = read(admin, post("/api/admin/board/tests/{id}/items/code/replace", id)).path("items").get(0);
      assertTrue(next.path("externalKey").asText().startsWith(prefix));
      assertNotEquals(first.path("taskId"), next.path("taskId"));
    } finally {
      db.update("delete from app_settings where key in ('session_date','attestation_variant')");
      db.update("update tasks set active=0 where mode='ATTESTATION' and external_key like ?", prefix + "%");
    }
  }

  @Test void anAttestationTakesOnlyPoolTasksWithinThePlanAndAnyPositiveTime() throws Exception {
    String admin = login("admin", "admin-pass");
    db.update("update tasks set active=0 where mode='ATTESTATION'");
    String token = createStudent("ap-a", "Ахмед", "AT-PLAN"); long a = studentId("ap-a");
    String beyond = skill("BT_AP_BEYOND", 99);
    for (var bad : List.of("0", "-1", "\"ten\"")) expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON)
        .content("{\"userId\":" + a + ",\"language\":\"JAVA\",\"format\":\"ATTESTATION\",\"minutes\":" + bad + "}"), status().isBadRequest(), "INVALID_MINUTES");
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + a + ",\"format\":\"EXAM\"}"), status().isBadRequest(), "INVALID_FORMAT");
    expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + a + ",\"language\":\"JAVA\",\"format\":\"ATTESTATION\"}"), status().isBadRequest(), "NO_ATTESTATION_TASK");
    // The plan: the group's first lesson 30 days ago, the session in 30 days — half of the course; a task beyond it does not fit.
    lesson(a, START.minus(Duration.ofDays(30)), true);
    db.update("insert into app_settings(key,value) values('session_date',?) on conflict(key) do update set value=excluded.value", LocalDate.ofInstant(START, ZoneOffset.UTC).plusDays(30).toString());
    try {
      String first = db.queryForObject("select code from skills where language='JAVA' order by block_no,sort_order,code limit 1", String.class);
      attestationTask(beyond, "attest:ap-beyond", null);
      expect(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content("{\"userId\":" + a + ",\"language\":\"JAVA\",\"format\":\"ATTESTATION\"}"), status().isBadRequest(), "NO_ATTESTATION_TASK");
      long fits = attestationTask(first, "attest:ap-first", null);
      var board = read(admin, get("/api/admin/board").param("group", "AT-PLAN").param("language", "JAVA"));
      assertEquals(1, board.path("attestation").path("tasks").asInt()); assertEquals(2, board.path("attestation").path("total").asInt());
      var called = callAttestation(admin, a, 2.5);
      assertEquals(150, called.path("durationSeconds").asInt(), "fractions of a minute are fine, no upper limit");
      var edited = read(admin, patch("/api/admin/board/tests/{id}/call", called.path("id").asLong()).contentType(MediaType.APPLICATION_JSON).content("{\"minutes\":45,\"kinds\":[\"parsons\"]}"));
      assertEquals(2700, edited.path("durationSeconds").asInt()); assertEquals(List.of("code"), texts(edited.path("kinds")), "an attestation keeps its one item");
      var recalled = read(admin, post("/api/admin/board/tests/{id}/recall", called.path("id").asLong()));
      assertEquals("ATTESTATION", recalled.path("format").asText()); assertEquals(2700, recalled.path("durationSeconds").asInt());
      long id = read(token, post("/api/board/tests/{id}/start", recalled.path("id").asLong())).path("id").asLong();
      var item = adminTest(admin, id).path("items").get(0);
      assertEquals(fits, item.path("taskId").asLong()); assertEquals(1, item.path("covers").asInt()); assertEquals(board.path("pace").path("topics").asInt(), item.path("planTopics").asInt());
      // The attestation the teacher holds (owner, 2026-12-13: a choice of the few attestations instead of a plan date).
      expect(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"attestationVariant\":\"26.10\"}"), status().isBadRequest(), "INVALID_SETTINGS");
      var variants = read(admin, get("/api/admin/board/settings")).path("attestationVariants");
      List<String> ids = new ArrayList<>(); variants.forEach(v -> ids.add(v.path("id").asText()));
      assertEquals(List.of("2026-10-26", "2026-11-16", "2026-12-01", "2026-12-14", "zachet"), ids);
      db.update("update tasks set active=1 where mode='ATTESTATION' and language='JAVA' and (external_key like 'attest:java-zach44-%' or external_key like 'attest:java-att32-%')");
      int zachet = count("select count(*) from tasks where active=1 and external_key like 'attest:java-zach44-%'");
      assertTrue(zachet >= 10, "the «Зачёт» pool ships with the bank");
      var auto = read(admin, get("/api/admin/board").param("group", "AT-PLAN").param("language", "JAVA")).path("attestation");
      assertTrue(auto.path("variant").isNull()); assertEquals(1, auto.path("tasks").asInt(), "without a choice «Зачёт» is never given and the plan still limits the topics");
      var settings = read(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"attestationVariant\":\"zachet\"}"));
      assertEquals("zachet", settings.path("attestationVariant").asText()); assertTrue(settings.path("studentStart").asBoolean(), "the other setting stays");
      var chosen = read(admin, get("/api/admin/board").param("group", "AT-PLAN").param("language", "JAVA")).path("attestation");
      assertEquals("Зачёт", chosen.path("variantTitle").asText()); assertEquals(zachet, chosen.path("tasks").asInt()); assertTrue(chosen.path("planTopics").isNull(), "«Зачёт» covers the whole course");
      long id2 = read(token, post("/api/board/tests/{id}/start", callAttestation(admin, a, null).path("id").asLong())).path("id").asLong();
      var zachetItem = adminTest(admin, id2).path("items").get(0);
      assertTrue(zachetItem.path("externalKey").asText().startsWith("attest:java-zach44-"), zachetItem.toString());
      read(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"attestationVariant\":\"2026-12-01\"}"));
      var december = read(admin, get("/api/admin/board").param("group", "AT-PLAN").param("language", "JAVA")).path("attestation");
      assertEquals("2026-12-01", december.path("planDate").asText());
      assertEquals(count("select count(*) from tasks where active=1 and external_key like 'attest:java-att32-%'"), december.path("tasks").asInt(), "only the tasks of the chosen attestation");
      // The earlier setting of a plan date still counts when it names an attestation.
      db.update("delete from app_settings where key='attestation_variant'");
      db.update("insert into app_settings(key,value) values('attestation_plan_date','2026-12-01')");
      assertEquals("2026-12-01", read(admin, get("/api/admin/board/settings")).path("attestationVariant").asText());
      assertTrue(read(admin, put("/api/admin/board/settings").contentType(MediaType.APPLICATION_JSON).content("{\"attestationVariant\":null}")).path("attestationVariant").isNull());
    } finally { db.update("delete from app_settings where key in ('session_date','attestation_plan_date','attestation_variant')"); db.update("update tasks set active=0 where mode='ATTESTATION'"); }
  }

  @Test void theAttestationPoolIsLoadedByKeyAndRetiresWhatLeftTheBank(@Autowired AttestationBank bank) throws Exception {
    String topic = skill("BT_AB", 2);
    var task = json.readTree("{\"key\":\"attest:ab-one\",\"language\":\"JAVA\",\"skill\":\"" + topic + "\",\"difficulty\":3,\"title\":\"Сквозная\",\"statement\":\"s\",\"starter\":\"st\","
        + "\"testSource\":\"class TestHarness {}\",\"testFileName\":\"TestHarness.java\",\"goalJson\":\"{\\\"kind\\\":\\\"OUTPUT_TEXT\\\"}\",\"reference\":\"ref\","
        + "\"wrong\":[{\"description\":\"d\",\"source\":\"w\"}],\"cases\":[{\"ordinal\":1,\"input\":\"\",\"expected\":\"ok\\n\",\"public\":true}]}");
    var bankJson = json.createObjectNode(); bankJson.putArray("tasks").add(task);
    bank.load(AttestationBank.ATTESTATION, bankJson); bank.load(AttestationBank.ATTESTATION, bankJson);
    var rows = db.queryForList("select id,mode,active,source,reference_code from tasks where external_key='attest:ab-one'");
    assertEquals(1, rows.size(), "updated by key, not duplicated");
    assertEquals("ATTESTATION", rows.getFirst().get("mode")); assertEquals(1, ((Number) rows.getFirst().get("active")).intValue()); assertEquals("ref", rows.getFirst().get("reference_code"));
    assertEquals(1, count("select count(*) from task_cases where task_id=?", rows.getFirst().get("id")));
    bank.load(AttestationBank.ATTESTATION, json.readTree("{\"tasks\":[]}"));
    assertEquals(0, count("select active from tasks where external_key='attest:ab-one'"), "left the bank: deactivated, its tests stay readable");
  }

  @Test void theFirstStepCheckpointIsRecordedButNeverEndsTheAttestation() throws Exception {
    String admin = login("admin", "admin-pass");
    db.update("update tasks set active=0 where mode='ATTESTATION'");
    // The first step's check passes code with «STEP1» in it.
    when(runner.run(any(Language.class), anyString(), eq("FIRST_STEP"))).thenAnswer(call -> ((String) call.getArgument(1)).contains("STEP1")
        ? new PistonCodeRunner.Run(true, "ok", PistonCodeRunner.Outcome.PASSED)
        : new PistonCodeRunner.Run(false, "Нет класса Order", PistonCodeRunner.Outcome.CHECK_FAILED));
    String topic = skill("BT_CP", 99);
    for (int i = 1; i <= 3; i++) db.update("update tasks set first_step_source='FIRST_STEP' where id=?", attestationTask(topic, "attest:cp-" + i, "ref"));
    String tokenA = createStudent("cp-a", "Алан", "CP-1"), tokenB = createStudent("cp-b", "Бэла", "CP-1"), tokenC = createStudent("cp-c", "Вика", "CP-1");
    long a = studentId("cp-a"), b = studentId("cp-b"), c = studentId("cp-c");
    long idA = read(tokenA, post("/api/board/tests/{id}/start", callAttestation(admin, a, null).path("id").asLong())).path("id").asLong();
    long idB = read(tokenB, post("/api/board/tests/{id}/start", callAttestation(admin, b, null).path("id").asLong())).path("id").asLong();
    long idC = read(tokenC, post("/api/board/tests/{id}/start", callAttestation(admin, c, null).path("id").asLong())).path("id").asLong();
    var viewA = read(tokenA, get("/api/board/current")).path("test");
    assertEquals(START.plus(Duration.ofMinutes(10)).toString(), viewA.path("checkpoint").path("at").asText());
    assertTrue(viewA.path("checkpoint").path("status").isNull());
    // A run checks the first step while the checkpoint is pending: not done — the check's message; done — PASSED.
    now = START.plus(Duration.ofMinutes(2));
    var runA = read(tokenA, post("/api/board/tests/{id}/run", idA).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"nothing yet\"}"));
    assertEquals("Нет класса Order", runA.path("checkpoint").path("message").asText()); assertTrue(runA.path("checkpoint").path("status").isNull());
    var runB = read(tokenB, post("/api/board/tests/{id}/run", idB).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"class STEP1\"}"));
    assertEquals("PASSED", runB.path("checkpoint").path("status").asText());
    // The teacher sees when the code last changed: an autosave of the same code is not progress.
    now = START.plus(Duration.ofMinutes(3));
    read(tokenC, put("/api/board/tests/{id}/answers", idC).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"draft\"}"));
    now = START.plus(Duration.ofMinutes(4));
    read(tokenC, put("/api/board/tests/{id}/answers", idC).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"draft\"}"));
    assertEquals(START.plus(Duration.ofMinutes(3)).toString(), summaryOf(admin, "CP-1", idC).path("progressAt").asText());
    assertEquals(START.plus(Duration.ofMinutes(2)).toString(), summaryOf(admin, "CP-1", idA).path("progressAt").asText());
    // A pause moves a pending deadline with the end.
    read(admin, post("/api/admin/board/tests/{id}/pause", idC));
    now = START.plus(Duration.ofMinutes(5));
    read(admin, post("/api/admin/board/tests/{id}/resume", idC));
    assertEquals(START.plus(Duration.ofMinutes(11)).toString(), summaryOf(admin, "CP-1", idC).path("checkpoint").path("at").asText());
    // C does the step in the editor without running it: the deadline checks the autosaved code.
    read(tokenC, put("/api/board/tests/{id}/answers", idC).contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"class STEP1 {}\"}"));
    now = START.plus(Duration.ofMinutes(10)).plusSeconds(1);
    board.settle(now);
    var afterA = adminTest(admin, idA);
    // Not done by the deadline: only recorded for the teacher, the attestation goes on (owner, 2026-12-28).
    assertEquals("STARTED", afterA.path("status").asText()); assertEquals("FAILED", afterA.path("checkpoint").path("status").asText());
    assertEquals("STARTED", adminTest(admin, idB).path("status").asText());
    assertEquals("STARTED", adminTest(admin, idC).path("status").asText(), "its deadline moved with the pause");
    var currentA = read(tokenA, get("/api/board/current"));
    assertFalse(currentA.path("test").isNull()); assertTrue(currentA.path("checkpointFailedTestId").isMissingNode());
    assertTrue(read(tokenB, get("/api/board/current")).path("checkpointFailedTestId").isMissingNode());
    now = START.plus(Duration.ofMinutes(11)).plusSeconds(1);
    board.settle(now);
    var afterC = adminTest(admin, idC);
    assertEquals("STARTED", afterC.path("status").asText()); assertEquals("PASSED", afterC.path("checkpoint").path("status").asText());
  }

  @Test void anAttestationWithoutAFirstStepCheckHasNoCheckpoint() throws Exception {
    String admin = login("admin", "admin-pass");
    db.update("update tasks set active=0 where mode='ATTESTATION'");
    attestationTask(skill("BT_NOCP", 99), "attest:nocp-1", "ref");
    String token = createStudent("nocp-a", "Нина", "NOCP"); long user = studentId("nocp-a");
    long id = read(token, post("/api/board/tests/{id}/start", callAttestation(admin, user, null).path("id").asLong())).path("id").asLong();
    var run = read(token, post("/api/board/tests/{id}/run", id).contentType(MediaType.APPLICATION_JSON).content("{\"item\":\"code\",\"code\":\"x\"}"));
    assertTrue(run.path("checkpoint").isMissingNode() || run.path("checkpoint").isNull());
    now = START.plus(Duration.ofMinutes(12));
    board.settle(now);
    assertEquals("STARTED", adminTest(admin, id).path("status").asText());
    assertTrue(adminTest(admin, id).path("checkpoint").isMissingNode() || adminTest(admin, id).path("checkpoint").isNull());
  }

  @Test void theBankStoresTheFirstStepCheck(@Autowired AttestationBank bank) throws Exception {
    skill("BT_FS", 99);
    bank.load(AttestationBank.ATTESTATION, json.readTree("{\"tasks\":[{\"key\":\"attest:fs-one\",\"language\":\"JAVA\",\"skill\":\"BT_FS\",\"title\":\"t\",\"statement\":\"s\",\"starter\":\"x\",\"testSource\":\"T\",\"testFileName\":\"TestHarness.java\",\"goalJson\":\"{}\",\"firstStep\":{\"testSource\":\"STEP\",\"testFileName\":\"StepHarness.java\"}}]}"));
    assertEquals("STEP", db.queryForObject("select first_step_source from tasks where external_key='attest:fs-one'", String.class));
    bank.load(AttestationBank.ATTESTATION, json.readTree("{\"tasks\":[{\"key\":\"attest:fs-one\",\"language\":\"JAVA\",\"skill\":\"BT_FS\",\"title\":\"t\",\"statement\":\"s\",\"starter\":\"x\",\"testSource\":\"T\",\"testFileName\":\"TestHarness.java\",\"goalJson\":\"{}\"}]}"));
    assertNull(db.queryForObject("select first_step_source from tasks where external_key='attest:fs-one'", String.class), "the firstStep left the bank");
  }

  private JsonNode summaryOf(String admin, String group, long id) throws Exception {
    for (var t : read(admin, get("/api/admin/board").param("group", group).param("language", "JAVA")).path("active")) if (t.path("id").asLong() == id) return t;
    throw new AssertionError("no test " + id + " in the active list of " + group);
  }

  private long attestationTask(String skill, String key, String reference) {
    long id = task(skill, 3, "CURATED", key, "{\"kind\":\"OUTPUT_TEXT\",\"expectedOutput\":\"ok\\n\"}", reference);
    db.update("update tasks set mode='ATTESTATION',starter_code=?,title=? where id=?", "starter " + id, "Сквозная " + id, id);
    return id;
  }
  private JsonNode callAttestation(String admin, long user, Number minutes) throws Exception {
    var body = new LinkedHashMap<String, Object>(Map.of("userId", user, "language", "JAVA", "format", "ATTESTATION", "kinds", List.of("parsons"))); if (minutes != null) body.put("minutes", minutes);
    return read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
  }

  /**
   * A test of all three kinds can start (no plan: the range is the student's topics): the farther topic has a code task, the nearer one a fix task (difficulty 2, the
   * bug «b равно 3») and a parsons task with an extra line (difficulty 3, so that fix does not take it).
   */
  private void simpleBank(long user, String prefix) {
    String old = skill(prefix + "_OLD", 2), topic = skill(prefix, 2); // the code topic is the farther one
    passed(user, old, START.minus(Duration.ofDays(30))); passed(user, topic, START.minus(Duration.ofDays(1)));
    codeTask(topic, 1, "CURATED", "curated:" + prefix.toLowerCase() + ":1");
    fixTask(old, 2, "curated:" + prefix.toLowerCase() + "-fix:1", Map.of("b равно 3", "int a = 1;\nint b = 3;\nint c = 3;\nprint(a + b + c);\n"));
    parsonsTask(old, 3, "curated:" + prefix.toLowerCase() + "-parsons:1", true);
  }
  private JsonNode call(String admin, long user) throws Exception { return call(admin, user, null); }
  private JsonNode call(String admin, long user, List<String> kinds) throws Exception {
    var body = new LinkedHashMap<String, Object>(Map.of("userId", user, "language", "JAVA")); if (kinds != null) body.put("kinds", kinds);
    return read(admin, post("/api/admin/board/call").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
  }
  private JsonNode startTest(String admin, String token, long user) throws Exception { return startTest(admin, token, user, null); }
  private JsonNode startTest(String admin, String token, long user, List<String> kinds) throws Exception {
    return read(token, post("/api/board/tests/{id}/start", call(admin, user, kinds).path("id").asLong()));
  }
  private void finishNow(String admin, long id) throws Exception { read(admin, post("/api/admin/board/tests/{id}/finish", id)); }
  private JsonNode adminTest(String admin, long id) throws Exception { return read(admin, get("/api/admin/board/tests/{id}", id)); }
  /** The admin view once the background checks are done. */
  private JsonNode checked(String admin, long id) throws Exception {
    for (int i = 0; i < 100; i++) { var v = adminTest(admin, id); if (!v.path("results").isNull()) return v; Thread.sleep(50); }
    throw new AssertionError("test " + id + " was not checked");
  }
  /** The admin view once the background assessment is done. */
  private JsonNode assessed(String admin, long id) throws Exception {
    for (int i = 0; i < 100; i++) { var v = adminTest(admin, id); if (!"PENDING".equals(v.path("assessment").path("status").asText())) return v; Thread.sleep(50); }
    throw new AssertionError("test " + id + " was not assessed");
  }
  private static JsonNode member(JsonNode board, String login) { for (var m : board.path("members")) if (login.equals(m.path("login").asText())) return m; throw new AssertionError(login); }
  /** A parsons item's line ids by their text. */
  private static Map<String, String> idsOf(JsonNode item) { var ids = new HashMap<String, String>(); for (var l : item.path("lines")) ids.put(l.path("text").asText(), l.path("id").asText()); return ids; }
  private static List<String> texts(JsonNode array) { var list = new ArrayList<String>(); for (var n : array) list.add(n.asText()); return list; }
  private static Map<String, Object> result(String kind, boolean passed) { return Map.of("kind", kind, "passed", passed); }

  private String skill(String code, int block) {
    db.update("insert into skills(code,title,sort_order,prerequisite_code,block_no,language) values(?,?,?,null,?,'JAVA')", code, "Тема " + code, 10_000 + ++order, block);
    return code;
  }
  private long task(String skill, Integer difficulty, String source, String key, String goal, String reference) {
    long id = db.queryForObject("insert into tasks(skill_code,title,statement,starter_code,test_source,test_file_name,language,difficulty,mode,source,external_key,goal_json,reference_code) "
        + "values(?,?,'statement','','class TestHarness {}','TestHarness.java','JAVA',?,'NORMAL',?,?,?,?) returning id", Long.class, skill, "task " + UUID.randomUUID(), difficulty, source, key, goal, reference);
    db.update("insert into task_target_skills(task_id,skill_code) values(?,?)", id, skill);
    return id;
  }
  /** A task without a reference: only for the code item. */
  private long codeTask(String skill, int difficulty, String source, String key) {
    long id = task(skill, difficulty, source, key, "{\"kind\":\"OUTPUT_TEXT\",\"expectedOutput\":\"ok\\n\"}", null);
    db.update("update tasks set starter_code=?,title=? where id=?", "starter " + id, "Задача " + id, id);
    return id;
  }
  /** A task of the parsons shape; extra: a wrong solution replacing one line of the block (else one changing three lines — no extra line, no fix item). */
  private long parsonsTask(String skill, int difficulty, String key, boolean extra) {
    long id = codeTask(skill, difficulty, "CURATED", key);
    String wrong = extra ? PARSONS_REFERENCE.replace(BLOCK.get(1), EXTRA) : PARSONS_REFERENCE.replace(BLOCK.get(0), "        int x = 0;").replace(BLOCK.get(2), "        System.out.println(x);").replace(BLOCK.get(3), "        System.out.println();");
    db.update("update tasks set starter_code=?,reference_code=?,wrong_json=? where id=?", PARSONS_STARTER, PARSONS_REFERENCE, wrongJson(Map.of("ошибка", wrong)), id);
    return id;
  }
  /** A task with FIX_REFERENCE and the given wrong solutions (description → program). */
  private long fixTask(String skill, int difficulty, String key, Map<String, String> wrong) {
    long id = codeTask(skill, difficulty, "CURATED", key);
    db.update("update tasks set reference_code=?,wrong_json=? where id=?", FIX_REFERENCE, wrongJson(wrong), id);
    return id;
  }
  private String wrongJson(Map<String, String> wrong) {
    var list = new ArrayList<Map<String, String>>(); for (var e : new TreeMap<>(wrong).entrySet()) list.add(Map.of("description", e.getKey(), "source", e.getValue()));
    try { return json.writeValueAsString(list); } catch (Exception e) { throw new IllegalStateException(e); }
  }
  /** The first iteration of a topic completed by practice at `at`: a lesson, a passed submission, the iteration. */
  private void passed(long user, String skill, Instant at) {
    long lesson = lesson(user, at.minusSeconds(600), true);
    long t = task(skill, 1, "LLM", null, null, null); db.update("update tasks set active=0 where id=?", t);
    db.update("insert into submissions(lesson_id,task_id,source_code,passed,runner_output,created_at) values(?,?,'code',1,'ok',?)", lesson, t, sql(at));
    db.update("insert into skill_iterations(user_id,skill_code,iteration_number,lesson_id) values(?,?,1,?)", user, skill, lesson);
    db.update("insert into student_skills(user_id,skill_code,completed_iterations) values(?,?,1) on conflict(user_id,skill_code) do update set completed_iterations=1", user, skill);
  }
  private void confirm(long user, String skill) { db.update("insert into diagnostic_skill_results(user_id,skill_code,correct,total,confirmed) values(?,?,3,3,1)", user, skill); }
  private void credit(long user, long task) { db.update("insert into successful_task_credit(user_id,task_id) values(?,?)", user, task); }
  private long lesson(long user, Instant started, boolean finished) {
    return db.queryForObject("insert into lessons(user_id,lesson_number,language,language_lesson_number,started_at,finished_at,last_activity_at) values(?,(select coalesce(max(lesson_number),0)+1 from lessons where user_id=?),'JAVA',1,?,?,?) returning id",
        Long.class, user, user, sql(started), finished ? sql(started.plusSeconds(3600)) : null, started.toString());
  }
  /** Active in the course ten minutes ago, the lesson finished. */
  private void presentLesson(long user) { lesson(user, START.minus(Duration.ofMinutes(30)), true); db.update("update lessons set last_activity_at=? where user_id=?", START.minus(Duration.ofMinutes(10)).toString(), user); }
  private void finishedTest(long user, String group, Instant started, String grade) {
    db.update("insert into board_tests(user_id,group_name,language,status,called_at,call_expires_at,started_at,ends_at,finished_at,final_grade,results_json) values(?,?,'JAVA','FINISHED',?,?,?,?,?,?,'[]')",
        user, group, started.minusSeconds(60).toString(), started.plusSeconds(240).toString(), started.toString(), started.plusSeconds(360).toString(), started.plusSeconds(360).toString(), grade);
  }
  private static String sql(Instant at) { return at.toString().replace('T', ' ').substring(0, 19); }
  private long studentRow(String login, String name, String group) {
    return db.queryForObject("insert into users(login,password_hash,role,display_name,group_name) values(?,'-','STUDENT',?,?) returning id", Long.class, login, name, group);
  }
  private int count(String sql, Object... params) { return db.queryForObject(sql, Integer.class, params); }
  private static Set<String> fields(JsonNode node) { var names = new HashSet<String>(); node.fieldNames().forEachRemaining(names::add); return names; }

  private JsonNode read(String token, MockHttpServletRequestBuilder request) throws Exception {
    var response = mvc.perform(request.cookie(cookie(token))).andReturn().getResponse();
    assertEquals(200, response.getStatus(), response.getContentAsString());
    return json.readTree(response.getContentAsString());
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
  private String stationToken(String admin) throws Exception {
    return read(admin, post("/api/admin/board/stations")).path("token").asText();
  }
  private JsonNode station(String token, MockHttpServletRequestBuilder request) throws Exception {
    var response = mvc.perform(request.header("X-Board-Station", token)).andReturn().getResponse();
    assertEquals(200, response.getStatus(), response.getContentAsString());
    return json.readTree(response.getContentAsString());
  }
  private void stationExpect(String token, MockHttpServletRequestBuilder request, ResultMatcher status, String error) throws Exception {
    var body = json.readTree(mvc.perform(request.header("X-Board-Station", token)).andExpect(status).andReturn().getResponse().getContentAsString());
    assertEquals(error, body.path("error").asText(), body.toString());
  }
  private static JsonNode callOf(JsonNode station, long id) { for (var c : station.path("calls")) if (c.path("id").asLong() == id) return c; throw new AssertionError("no call " + id + " in " + station); }
  private static List<Long> longs(JsonNode array) { var list = new ArrayList<Long>(); for (var n : array) list.add(n.asLong()); return list; }
}
