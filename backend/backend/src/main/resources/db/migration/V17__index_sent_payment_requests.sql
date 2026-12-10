CREATE INDEX merchant_payment_request_merchant_time_idx
    ON merchant_payment_request(merchant_id, created_at DESC, id DESC);
