ALTER TABLE student_languages ADD COLUMN accelerated_mode INTEGER NOT NULL DEFAULT 0;
ALTER TABLE student_languages ADD COLUMN iteration_ledger_initialized INTEGER NOT NULL DEFAULT 0;
CREATE TABLE skill_iteration_credits (
 user_id INTEGER NOT NULL REFERENCES users(id),
 skill_code TEXT NOT NULL REFERENCES skills(code),
 task_id INTEGER NOT NULL REFERENCES tasks(id),
 lesson_id INTEGER NOT NULL REFERENCES lessons(id),
 iteration_number INTEGER NOT NULL,
 submission_id INTEGER NOT NULL REFERENCES submissions(id),
 PRIMARY KEY(user_id, skill_code, task_id)
);
CREATE INDEX skill_iteration_credits_topic ON skill_iteration_credits(user_id,skill_code,iteration_number,submission_id);
