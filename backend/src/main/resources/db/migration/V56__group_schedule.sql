-- The weekly class schedule (owner, 2026-12-08): the same every week, Moscow time. A slot is one class period with its
-- groups: one group or subgroup («ПИ-21/1»), or several at once — the whole group («ПИ-21/1» + «ПИ-21/2»). The teacher's
-- panel picks the slot's groups by itself while it runs (and 15 minutes before). language — the course, optional.
CREATE TABLE schedule_slots (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  weekday INTEGER NOT NULL CHECK(weekday BETWEEN 1 AND 7),
  starts_at TEXT NOT NULL,
  ends_at TEXT NOT NULL,
  language TEXT CHECK(language IN ('JAVA','PYTHON')),
  created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE TABLE schedule_slot_groups (
  slot_id INTEGER NOT NULL REFERENCES schedule_slots(id) ON DELETE CASCADE,
  group_name TEXT NOT NULL,
  PRIMARY KEY(slot_id, group_name)
);
