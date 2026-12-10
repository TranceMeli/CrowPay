CREATE INDEX voucher_redemption_history_idx
    ON voucher(redeemed_by, redeemed_at DESC, posting_id DESC)
    WHERE redeemed_by IS NOT NULL;

CREATE INDEX administration_credit_recipient_idx ON administration_credit(recipient_id);
