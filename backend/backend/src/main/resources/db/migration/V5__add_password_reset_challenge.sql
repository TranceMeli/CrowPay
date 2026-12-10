ALTER TABLE app_user
    ADD COLUMN password_reset_hash bytea UNIQUE,
    ADD COLUMN password_reset_expires_at timestamptz,
    ADD CONSTRAINT password_reset_challenge_complete CHECK (
        (password_reset_hash IS NULL) = (password_reset_expires_at IS NULL)
    );
