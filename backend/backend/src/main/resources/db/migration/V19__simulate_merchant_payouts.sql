INSERT INTO ledger_account(system_code) VALUES ('SIMULATED_PAYOUT');

CREATE TABLE merchant_payout_account (
    merchant_id uuid PRIMARY KEY REFERENCES merchant(id),
    challenge_hash bytea,
    challenge_expires_at timestamptz,
    verified_at timestamptz,
    CHECK (
        (verified_at IS NULL AND challenge_hash IS NOT NULL AND challenge_expires_at IS NOT NULL)
        OR (verified_at IS NOT NULL AND challenge_hash IS NULL AND challenge_expires_at IS NULL)
    )
);

CREATE TABLE merchant_payout (
    merchant_id uuid NOT NULL REFERENCES merchant_payout_account(merchant_id),
    request_id uuid NOT NULL,
    posting_id uuid NOT NULL UNIQUE REFERENCES ledger_transaction(id),
    created_by uuid NOT NULL REFERENCES app_user(id),
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    PRIMARY KEY (merchant_id, request_id)
);
