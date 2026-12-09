package ru.teacherstaff.adaptive;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.regex.Pattern;

/**
 * The weekly class schedule (V56): slots of a weekday, start and end (Moscow time, "HH:MM"), an optional course and one
 * or several groups (several — a class of the whole group, both subgroups). The teacher's panel uses it to pick the group
 * of the class going on now; nothing on the server depends on it.
 */
@RestController
@RequestMapping("/api/admin/schedule")
class GroupSchedule {
    private static final Logger log = LoggerFactory.getLogger(GroupSchedule.class);
    private static final Pattern TIME = Pattern.compile("([01]\\d|2[0-3]):[0-5]\\d");
    private final JdbcTemplate db;

    GroupSchedule(JdbcTemplate db) {
        this.db = db;
    }

    @SuppressWarnings("unchecked")
    private static long admin(HttpServletRequest r) {
        var u = (Map<String, Object>) r.getAttribute("user");
        if (u == null || !"ADMIN".equals(u.get("role"))) throw new ApiError("FORBIDDEN", "Нужна роль ADMIN");
        return ((Number) u.get("id")).longValue();
    }

    @GetMapping
    Map<String, Object> list(HttpServletRequest r) {
        admin(r);
        return Map.of("slots", slots());
    }

    /**
     * body: weekday (1 — Monday … 7 — Sunday), start, end ("HH:MM"), language (JAVA, PYTHON or null), groups (names).
     */
    @PostMapping
    @Transactional
    Map<String, Object> create(@RequestBody Map<String, Object> b, HttpServletRequest r) {
        long admin = admin(r);
        var slot = valid(b);
        long id = db.queryForObject("insert into schedule_slots(weekday,starts_at,ends_at,language) values(?,?,?,?) returning id", Long.class,
                slot.weekday(), slot.start(), slot.end(), slot.language());
        for (String g : slot.groups()) db.update("insert or ignore into schedule_slot_groups(slot_id,group_name) values(?,?)", id, g);
        log.info("Schedule slot {} added by admin {}: day {} {}–{} {} {}", id, admin, slot.weekday(), slot.start(), slot.end(), slot.language(), slot.groups());
        return Map.of("slots", slots());
    }

    @DeleteMapping("/{id}")
    @Transactional
    Map<String, Object> delete(@PathVariable long id, HttpServletRequest r) {
        long admin = admin(r);
        db.update("delete from schedule_slot_groups where slot_id=?", id);
        if (db.update("delete from schedule_slots where id=?", id) == 0) throw new ApiError("SLOT_NOT_FOUND", "Пары в расписании нет");
        log.info("Schedule slot {} removed by admin {}", id, admin);
        return Map.of("slots", slots());
    }

    record Slot(int weekday, String start, String end, String language, List<String> groups) {
    }

    Slot valid(Map<String, Object> b) {
        if (!(b.get("weekday") instanceof Number day) || day.intValue() < 1 || day.intValue() > 7)
            throw new ApiError("INVALID_SLOT", "Выбери день недели");
        if (!(b.get("start") instanceof String start) || !TIME.matcher(start).matches() || !(b.get("end") instanceof String end) || !TIME.matcher(end).matches())
            throw new ApiError("INVALID_SLOT", "Укажи начало и конец пары в формате ЧЧ:ММ");
        if (end.compareTo(start) <= 0) throw new ApiError("INVALID_SLOT", "Конец пары должен быть позже начала");
        Object lang = b.get("language");
        String language = lang == null || "".equals(lang) ? null : Language.parse((String) lang).name();
        var known = new HashSet<>(db.queryForList("select distinct group_name from users where role='STUDENT' and group_name is not null", String.class));
        var groups = new ArrayList<String>();
        if (b.get("groups") instanceof List<?> list)
            for (Object g : list) if (g instanceof String name && known.contains(name) && !groups.contains(name)) groups.add(name);
        if (groups.isEmpty()) throw new ApiError("INVALID_SLOT", "Выбери хотя бы одну группу");
        return new Slot(day.intValue(), start, end, language, groups);
    }

    List<Map<String, Object>> slots() {
        var groups = new HashMap<Long, List<String>>();
        db.query("select slot_id,group_name from schedule_slot_groups order by group_name", rs -> {
            groups.computeIfAbsent(rs.getLong(1), k -> new ArrayList<>()).add(rs.getString(2));
        });
        var result = new ArrayList<Map<String, Object>>();
        for (var row : db.queryForList("select id,weekday,starts_at,ends_at,language from schedule_slots order by weekday,starts_at,id")) {
            var slot = new LinkedHashMap<String, Object>();
            slot.put("id", row.get("id"));
            slot.put("weekday", row.get("weekday"));
            slot.put("start", row.get("starts_at"));
            slot.put("end", row.get("ends_at"));
            slot.put("language", row.get("language"));
            slot.put("groups", groups.getOrDefault(((Number) row.get("id")).longValue(), List.of()));
            result.add(slot);
        }
        return result;
    }
}
