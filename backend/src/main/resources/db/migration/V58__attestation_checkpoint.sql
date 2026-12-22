-- «Контрольная точка» of an attestation (owner, 2026-12-21): the check of the task's first step (tasks.first_step_source,
-- from the bank's firstStep) must pass within the first minutes, else the attestation ends. board_tests.checkpoint_at — its
-- deadline (null: no checkpoint), checkpoint_status — PASSED | FAILED | UNAVAILABLE (Piston was down at the deadline),
-- null while pending; progress_at — the last change of the student's code, for the teacher's «не продвигается».
alter table tasks add column first_step_source text;
alter table board_tests add column checkpoint_at text;
alter table board_tests add column checkpoint_status text;
alter table board_tests add column progress_at text;
