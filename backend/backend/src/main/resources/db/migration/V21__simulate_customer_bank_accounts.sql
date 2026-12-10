CREATE TABLE customer_bank_account (
    user_id uuid PRIMARY KEY REFERENCES app_user(id),
    challenge_hash bytea,
    challenge_expires_at timestamptz,
    verified_at timestamptz,
    CHECK (
        (verified_at IS NULL AND challenge_hash IS NOT NULL AND challenge_expires_at IS NOT NULL)
        OR (verified_at IS NOT NULL AND challenge_hash IS NULL AND challenge_expires_at IS NULL)
    )
);

CREATE TABLE customer_bank_transaction (
    user_id uuid NOT NULL REFERENCES customer_bank_account(user_id),
    request_id uuid NOT NULL,
    posting_id uuid NOT NULL UNIQUE REFERENCES ledger_transaction(id),
    kind varchar(10) NOT NULL CHECK (kind IN ('DEPOSIT', 'WITHDRAWAL')),
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (user_id, request_id)
);

CREATE INDEX customer_bank_transaction_history_idx
    ON customer_bank_transaction(user_id, created_at DESC, posting_id DESC);
