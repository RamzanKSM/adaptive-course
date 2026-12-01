-- A topic gets a history only when accelerated mode is used. Legacy histories remain replayed from submissions.
CREATE TABLE accelerated_progress_history (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  skill_code TEXT NOT NULL REFERENCES skills(code),
  completed INTEGER NOT NULL, successes INTEGER NOT NULL, mastered INTEGER NOT NULL,
  accelerated INTEGER NOT NULL, created_at TEXT NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX accelerated_progress_history_lookup ON accelerated_progress_history(user_id, skill_code, id);

CREATE TRIGGER accelerated_progress_insert AFTER INSERT ON student_skills
WHEN (NEW.completed_iterations <> 0 OR NEW.iteration_successes <> 0 OR NEW.mastered <> 0)
 AND (COALESCE((SELECT sl.accelerated_mode FROM student_languages sl JOIN skills s ON s.language=sl.language WHERE sl.user_id=NEW.user_id AND s.code=NEW.skill_code),0)=1
 OR EXISTS(SELECT 1 FROM accelerated_progress_history h WHERE h.user_id=NEW.user_id AND h.skill_code=NEW.skill_code))
BEGIN
 INSERT INTO accelerated_progress_history(user_id,skill_code,completed,successes,mastered,accelerated)
 SELECT NEW.user_id,NEW.skill_code,NEW.completed_iterations,NEW.iteration_successes,NEW.mastered,COALESCE((SELECT sl.accelerated_mode FROM student_languages sl JOIN skills s ON s.language=sl.language WHERE sl.user_id=NEW.user_id AND s.code=NEW.skill_code),0);
END;
CREATE TRIGGER accelerated_progress_update AFTER UPDATE OF completed_iterations,iteration_successes,mastered ON student_skills
WHEN (OLD.completed_iterations IS NOT NEW.completed_iterations OR OLD.iteration_successes IS NOT NEW.iteration_successes OR OLD.mastered IS NOT NEW.mastered)
 AND (COALESCE((SELECT sl.accelerated_mode FROM student_languages sl JOIN skills s ON s.language=sl.language WHERE sl.user_id=NEW.user_id AND s.code=NEW.skill_code),0)=1
 OR EXISTS(SELECT 1 FROM accelerated_progress_history h WHERE h.user_id=NEW.user_id AND h.skill_code=NEW.skill_code))
BEGIN
 INSERT INTO accelerated_progress_history(user_id,skill_code,completed,successes,mastered,accelerated)
 SELECT NEW.user_id,NEW.skill_code,NEW.completed_iterations,NEW.iteration_successes,NEW.mastered,COALESCE((SELECT sl.accelerated_mode FROM student_languages sl JOIN skills s ON s.language=sl.language WHERE sl.user_id=NEW.user_id AND s.code=NEW.skill_code),0);
END;
