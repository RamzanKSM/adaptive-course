create table practice_drafts (
    practice_id integer primary key references topic_retakes(id) on delete cascade,
    code text not null,
    updated_at text not null
);
