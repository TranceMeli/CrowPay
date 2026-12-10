ALTER TABLE merchant ADD COLUMN blocked_at timestamptz;

CREATE INDEX merchant_payment_customer_time_idx ON merchant_payment(customer_id, created_at DESC, id DESC);
CREATE INDEX merchant_payment_merchant_time_idx ON merchant_payment(merchant_id, created_at DESC, id DESC);

CREATE TABLE payment_limit (
    kind varchar(12) PRIMARY KEY CHECK (kind IN ('P2P', 'MERCHANT')),
    single_limit numeric(19,2) NOT NULL CHECK (single_limit > 0),
    daily_limit numeric(19,2) NOT NULL CHECK (daily_limit >= single_limit),
    monthly_limit numeric(19,2) NOT NULL CHECK (monthly_limit >= daily_limit)
);

CREATE TABLE administration_event (
    id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    actor_id uuid NOT NULL REFERENCES app_user(id),
    action varchar(40) NOT NULL,
    target text NOT NULL,
    details jsonb NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
