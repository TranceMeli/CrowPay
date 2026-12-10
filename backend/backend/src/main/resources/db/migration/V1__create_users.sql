CREATE TABLE app_user (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    payflow_id uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
    username varchar(50) NOT NULL CHECK (username = btrim(username) AND username <> ''),
    email varchar(254) NOT NULL CHECK (email = btrim(email) AND email <> ''),
    password_hash text NOT NULL CHECK (password_hash LIKE '$argon2id$%' AND length(password_hash) > 10),
    role varchar(16) NOT NULL DEFAULT 'USER' CHECK (role IN ('USER', 'ADMIN')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP,
    email_verified_at timestamptz,
    blocked_at timestamptz
);

CREATE UNIQUE INDEX app_user_username_ci_key ON app_user (lower(username));
CREATE UNIQUE INDEX app_user_email_ci_key ON app_user (lower(email));
