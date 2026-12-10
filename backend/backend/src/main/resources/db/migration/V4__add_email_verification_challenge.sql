ALTER TABLE app_user
    ADD COLUMN email_verification_hash bytea,
    ADD COLUMN email_verification_expires_at timestamptz,
    ADD CONSTRAINT email_verification_challenge_complete CHECK (
        (email_verification_hash IS NULL) = (email_verification_expires_at IS NULL)
        AND (email_verified_at IS NULL OR email_verification_hash IS NULL)
    );
