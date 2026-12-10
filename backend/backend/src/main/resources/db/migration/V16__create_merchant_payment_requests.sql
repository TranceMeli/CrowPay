CREATE TABLE merchant_payment_request (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    customer_id uuid NOT NULL REFERENCES app_user(id),
    created_by uuid NOT NULL REFERENCES app_user(id),
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    description varchar(160) NOT NULL,
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    payment_id uuid UNIQUE REFERENCES merchant_payment(id)
);

CREATE INDEX merchant_payment_request_customer_time_idx
    ON merchant_payment_request(customer_id, created_at DESC, id DESC);
