-- The task a chat message was about (owner, 2026-12-08): the teacher sees a lesson's tasks as a compact list, each with its
-- attempts and assistant messages in time order. The current unsolved task, or the task just solved before «Следующая задача».
-- Older messages stay null; the lesson view places them by time.
ALTER TABLE chat_messages ADD COLUMN task_id INTEGER;
