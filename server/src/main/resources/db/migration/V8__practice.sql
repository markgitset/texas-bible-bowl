-- Practice: what each person has studied, remembers, and has done, keyed to the same `people` rows
-- registration uses. Everything personal goes with the person (ON DELETE CASCADE) and is erased after a
-- season's book is retired (practice_settings.retired_day). Days are epoch days, Central time. Study sets
-- are strict StandardStudySet slugs ("acts").

-- `users` is altered before anything touches `people`, the order signing up uses, so that a sign-up on the old
-- server and this migration can't each wait for the other.
--
-- The PIN an adult sets to switch who is practicing on a shared device. Tries are counted here so that
-- a four-digit PIN can't be guessed: five failures and only the account password works.
ALTER TABLE users ADD COLUMN practice_pin_hash VARCHAR(512);
ALTER TABLE users ADD COLUMN practice_pin_failures INTEGER DEFAULT 0 NOT NULL;

-- One row per person and study set they have practiced in any way: every other write makes sure of it, so
-- this is the one place that says who has practice history and when it was retired.
CREATE TABLE practice_settings (
    person_id VARCHAR(36) NOT NULL,
    study_set VARCHAR(64) NOT NULL,
    through_chapter VARCHAR(8),              -- ChapterRef.serialize() ("ACT9"); null = never chosen
    retired_day INTEGER,                     -- first day another book was current; null = still in use
    CONSTRAINT practice_settings_pkey PRIMARY KEY (person_id, study_set),
    CONSTRAINT fk_practice_settings_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);

CREATE TABLE practice_memory (
    person_id VARCHAR(36) NOT NULL,
    study_set VARCHAR(64) NOT NULL,
    item_key TEXT NOT NULL,
    level INTEGER NOT NULL,
    due_day INTEGER NOT NULL,
    CONSTRAINT practice_memory_pkey PRIMARY KEY (person_id, study_set, item_key),
    CONSTRAINT practice_memory_level CHECK (level BETWEEN 0 AND 5),
    CONSTRAINT fk_practice_memory_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);

CREATE TABLE practice_sessions (
    id VARCHAR(36) NOT NULL,
    person_id VARCHAR(36) NOT NULL,
    study_set VARCHAR(64) NOT NULL,
    day INTEGER NOT NULL,
    chapter VARCHAR(8),                      -- ChapterRef.serialize(); null = the daily review
    questions TEXT NOT NULL,                 -- JSON list of PracticeQuestionDto
    answers TEXT NOT NULL,                   -- JSON: question index -> right/wrong for each try
    completed BOOLEAN DEFAULT FALSE NOT NULL,
    CONSTRAINT practice_sessions_pkey PRIMARY KEY (id),
    CONSTRAINT fk_practice_sessions_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);
CREATE INDEX practice_sessions_person_idx ON practice_sessions (person_id, study_set, day);
-- One daily review a day, however many tabs or taps ask for it.
CREATE UNIQUE INDEX practice_sessions_one_daily ON practice_sessions (person_id, study_set, day) WHERE chapter IS NULL;

CREATE TABLE find_verse_runs (
    id VARCHAR(36) NOT NULL,                 -- chosen by the browser, so a resend is recognized
    person_id VARCHAR(36) NOT NULL,
    study_set VARCHAR(64) NOT NULL,
    day INTEGER NOT NULL,
    total INTEGER NOT NULL,
    right_count INTEGER NOT NULL,
    elapsed_ms BIGINT NOT NULL,
    saved_order BIGINT GENERATED ALWAYS AS IDENTITY, -- which came last, within a day
    CONSTRAINT find_verse_runs_pkey PRIMARY KEY (id),
    CONSTRAINT fk_find_verse_runs_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);
CREATE INDEX find_verse_runs_person_idx ON find_verse_runs (person_id, study_set, day);

-- Totals only, never who answered: kept when people's practice is erased. The first_* columns count only
-- people's first try at an item, since a question everyone has seen six times looks easy.
CREATE TABLE question_stats (
    study_set VARCHAR(64) NOT NULL,
    question_key TEXT NOT NULL,
    division VARCHAR(12) NOT NULL,           -- Division name; '' = unknown
    asked INTEGER DEFAULT 0 NOT NULL,
    right_count INTEGER DEFAULT 0 NOT NULL,
    total_ms BIGINT DEFAULT 0 NOT NULL,
    first_asked INTEGER DEFAULT 0 NOT NULL,
    first_right INTEGER DEFAULT 0 NOT NULL,
    first_total_ms BIGINT DEFAULT 0 NOT NULL,
    CONSTRAINT question_stats_pkey PRIMARY KEY (study_set, question_key, division)
);
