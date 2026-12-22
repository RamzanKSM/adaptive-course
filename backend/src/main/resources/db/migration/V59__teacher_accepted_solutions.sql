-- «Засчитать» (owner, 2026-12-21): the teacher accepts a solution the checks rejected. In a lesson the attempt becomes
-- passed and keeps who accepted it and when; in a test at the board / an attestation the teacher's accepted items
-- (item keys) count as fully right for the suggested grade.
alter table submissions add column accepted_at text;
alter table submissions add column accepted_by integer references users(id);
alter table board_tests add column accepted_items_json text;
