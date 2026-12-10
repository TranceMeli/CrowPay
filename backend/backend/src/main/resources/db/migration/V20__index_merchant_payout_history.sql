CREATE INDEX merchant_payout_merchant_time_idx
    ON merchant_payout(merchant_id, created_at DESC, posting_id DESC);
