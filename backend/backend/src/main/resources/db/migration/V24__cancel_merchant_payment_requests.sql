ALTER TABLE merchant_payment_request
    ADD COLUMN cancelled_at timestamptz,
    ADD CONSTRAINT merchant_payment_request_one_outcome
        CHECK (payment_id IS NULL OR cancelled_at IS NULL);
