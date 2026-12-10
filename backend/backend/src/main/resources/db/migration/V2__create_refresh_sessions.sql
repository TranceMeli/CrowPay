CREATE TABLE refresh_session (
    id uuid PRIMARY KEY,
    user_id uuid NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
    generation bigint NOT NULL DEFAULT 0,
    expires_at timestamptz NOT NULL
);

CREATE INDEX refresh_session_user_idx ON refresh_session (user_id);

CREATE TABLE refresh_token (
    token_hash bytea PRIMARY KEY,
    session_id uuid NOT NULL REFERENCES refresh_session(id) ON DELETE CASCADE,
    generation bigint NOT NULL,
    UNIQUE (session_id, generation)
);
