-- Live games. No server owns a game: everything about one is in these tables, so any machine can show it, change it or
-- carry it on after another stops. All of it is erased when the host closes the game, or two hours after anyone last did
-- anything. Only game_shares and game_hosts outlive a game. Times are epoch milliseconds.

-- What share of questions, in percent, someone is expected to get right, which sets their head start. It carries over
-- from one season to the next, unlike practice_*, and goes with the person or when their practice is erased by hand.
CREATE TABLE game_shares (
    person_id VARCHAR(36) NOT NULL,
    share INTEGER NOT NULL,
    CONSTRAINT game_shares_pkey PRIMARY KEY (person_id),
    CONSTRAINT game_shares_share CHECK (share BETWEEN 0 AND 100),
    CONSTRAINT fk_game_shares_person_id__id FOREIGN KEY (person_id) REFERENCES people(id) ON DELETE CASCADE
);

-- Whatever changes a game locks its row and raises its version, which is how other machines notice.
CREATE TABLE live_games (
    id VARCHAR(36) NOT NULL,
    code VARCHAR(5) NOT NULL,                -- what players type
    host_user_id VARCHAR(36) NOT NULL,
    version BIGINT NOT NULL,
    state TEXT NOT NULL,                     -- JSON GameState, without the players' answers
    last_active_ms BIGINT NOT NULL,
    CONSTRAINT live_games_pkey PRIMARY KEY (id),
    CONSTRAINT live_games_code UNIQUE (code),
    CONSTRAINT live_games_host UNIQUE (host_user_id), -- one game at a time
    CONSTRAINT fk_live_games_host_user_id__id FOREIGN KEY (host_user_id) REFERENCES users(id) ON DELETE CASCADE
);

-- Apart from the state, so that a room full of people answering at once don't wait for each other.
CREATE TABLE live_answers (
    game_id VARCHAR(36) NOT NULL,
    question INTEGER NOT NULL,               -- index, from 0
    player_id VARCHAR(36) NOT NULL,          -- a GamePlayer.id in the state, never a person
    choice INTEGER NOT NULL,
    correct BOOLEAN NOT NULL,
    elapsed_ms BIGINT NOT NULL,
    points INTEGER NOT NULL,
    CONSTRAINT live_answers_pkey PRIMARY KEY (game_id, question, player_id),
    CONSTRAINT fk_live_answers_game_id__id FOREIGN KEY (game_id) REFERENCES live_games(id) ON DELETE CASCADE
);

-- Whose screens are connected, to any machine. A machine keeps moving seen_until_ms on while it has the screen, so that a
-- machine which stops without a word can't leave a game waiting for people who are gone.
CREATE TABLE live_seen (
    game_id VARCHAR(36) NOT NULL,
    player_id VARCHAR(36) NOT NULL,          -- 'host' for the big screen
    seen_until_ms BIGINT NOT NULL,
    CONSTRAINT live_seen_pkey PRIMARY KEY (game_id, player_id),
    CONSTRAINT fk_live_seen_game_id__id FOREIGN KEY (game_id) REFERENCES live_games(id) ON DELETE CASCADE
);

-- What each host is offered next time. Closing the account deletes it.
CREATE TABLE game_hosts (
    user_id VARCHAR(36) NOT NULL,
    memory TEXT NOT NULL,                    -- JSON HostMemory: the settings, and what the last two games asked
    CONSTRAINT game_hosts_pkey PRIMARY KEY (user_id),
    CONSTRAINT fk_game_hosts_user_id__id FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
);
