-- Server drafts of lesson tasks (UX audit 2026-12-29): the code a student types is kept on the server as well as in the
-- browser, so a task started in class opens with the same code at home. One row per student and task, removed once the
-- task is solved. Re-takes keep their drafts here too; the practice attestation keeps its own (practice_drafts).
CREATE TABLE task_drafts (
  user_id INTEGER NOT NULL REFERENCES users(id) ON DELETE CASCADE,
  task_id INTEGER NOT NULL REFERENCES tasks(id) ON DELETE CASCADE,
  code TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (user_id, task_id)
);
