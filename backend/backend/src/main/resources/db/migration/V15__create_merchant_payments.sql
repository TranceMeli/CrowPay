CREATE TABLE merchant_payment (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id uuid NOT NULL REFERENCES app_user(id),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    request_id uuid NOT NULL,
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    restricted_amount numeric(19,2) NOT NULL CHECK (restricted_amount >= 0),
    wallet_posting_id uuid UNIQUE REFERENCES ledger_transaction(id),
    restricted_posting_id uuid UNIQUE REFERENCES ledger_transaction(id),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (customer_id, request_id),
    CHECK (restricted_amount <= amount),
    CHECK ((wallet_posting_id IS NULL) = (restricted_amount = amount)),
    CHECK ((restricted_posting_id IS NULL) = (restricted_amount = 0))
);
