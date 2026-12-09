-- Hard mode without the teacher's permission (owner, 2026-12-08: «автовключение хард режима», variant «а»): every student
-- who passed the course once gets the switch and turns the mode on himself. users.hard_mode_allowed now means «not
-- forbidden»: 1 for everyone, the teacher turns it off in the student's card to forbid hard mode to one student.
UPDATE users SET hard_mode_allowed = 1 WHERE role = 'STUDENT';
