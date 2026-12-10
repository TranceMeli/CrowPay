CREATE TABLE login_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    occurred_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    address_key bytea NOT NULL,
    username_key bytea NOT NULL,
    outcome text NOT NULL CHECK (outcome IN ('SUCCESS', 'FAILURE', 'THROTTLED')),
    pair_limit_reached boolean NOT NULL DEFAULT false,
    ip_limit_reached boolean NOT NULL DEFAULT false,
    CHECK (outcome = 'FAILURE' OR NOT (pair_limit_reached OR ip_limit_reached))
);

CREATE INDEX login_event_recent_failures ON login_event (address_key, occurred_at)
    WHERE outcome = 'FAILURE';
