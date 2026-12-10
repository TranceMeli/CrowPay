CREATE TABLE voucher (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    code_hash bytea NOT NULL UNIQUE,
    amount numeric(19,2) NOT NULL CHECK (amount IN (10, 25, 50, 100)),
    issued_by uuid NOT NULL REFERENCES app_user(id),
    issued_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at timestamptz NOT NULL,
    blocked_at timestamptz,
    redeemed_by uuid REFERENCES app_user(id),
    redeemed_at timestamptz,
    posting_id uuid UNIQUE REFERENCES ledger_transaction(id),
    CHECK (num_nonnulls(redeemed_by, redeemed_at, posting_id) IN (0, 3)),
    CHECK (blocked_at IS NULL OR redeemed_at IS NULL)
);
