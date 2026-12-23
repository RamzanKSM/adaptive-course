-- Video lectures (owner, 2026-12-23): short videos on course topics. The teacher uploads them in «Видеолекции» and links
-- each to one or several topics; a student whose current task is on such a topic is offered the video beside the lecture.
-- Watching is optional and never moves progress. Files live in app.video.dir (APP_VIDEO_DIR), not in the database.
-- file_name / subtitles_file: names inside that folder (null — not uploaded yet). active=0 — hidden from students.
CREATE TABLE videos (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  language TEXT NOT NULL,
  title TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  file_name TEXT,
  duration_seconds REAL,
  size_bytes INTEGER,
  uploaded_at TEXT,
  subtitles_file TEXT,
  active INTEGER NOT NULL DEFAULT 1,
  created_at TEXT NOT NULL,
  created_by INTEGER REFERENCES users(id)
);
CREATE TABLE video_skills (
  video_id INTEGER NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  skill_code TEXT NOT NULL REFERENCES skills(code),
  PRIMARY KEY(video_id, skill_code)
);
CREATE INDEX video_skills_skill ON video_skills(skill_code);
-- One row per student and video. position_seconds — where the player stopped (the next opening continues from there);
-- max_position_seconds — the farthest point reached; watched_seconds — time actually played (seeking adds nothing);
-- completed_at — first time the end was reached with most of the video played (VideoLectures.completed).
CREATE TABLE video_views (
  user_id INTEGER NOT NULL REFERENCES users(id),
  video_id INTEGER NOT NULL REFERENCES videos(id) ON DELETE CASCADE,
  opened_at TEXT NOT NULL,
  last_seen_at TEXT NOT NULL,
  opens INTEGER NOT NULL DEFAULT 1,
  position_seconds REAL NOT NULL DEFAULT 0,
  max_position_seconds REAL NOT NULL DEFAULT 0,
  watched_seconds REAL NOT NULL DEFAULT 0,
  completed_at TEXT,
  PRIMARY KEY(user_id, video_id)
);
CREATE INDEX video_views_video ON video_views(video_id);
