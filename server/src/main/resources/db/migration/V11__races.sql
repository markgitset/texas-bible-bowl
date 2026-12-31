-- Answers in a race, where each player has their own order of questions. Each says where it left the player, so that the
-- latest is all it takes to show them. Erased when the next race begins, or with the game.
CREATE TABLE race_answers (
    game_id VARCHAR(36) NOT NULL,
    player_id VARCHAR(36) NOT NULL,          -- a GamePlayer.id in the state, never a person
    number INTEGER NOT NULL,                 -- which of the player's own answers, from 0
    question INTEGER NOT NULL,               -- index, from 0
    choice INTEGER NOT NULL,
    correct BOOLEAN NOT NULL,
    elapsed_ms BIGINT NOT NULL,
    answered_at_ms BIGINT NOT NULL,
    run INTEGER NOT NULL,                    -- right in a row, head start included
    best INTEGER NOT NULL,                   -- the longest run so far
    next INTEGER NOT NULL,                   -- the question that follows, by index
    CONSTRAINT race_answers_pkey PRIMARY KEY (game_id, player_id, number),
    CONSTRAINT fk_race_answers_game_id__id FOREIGN KEY (game_id) REFERENCES live_games(id) ON DELETE CASCADE
);
