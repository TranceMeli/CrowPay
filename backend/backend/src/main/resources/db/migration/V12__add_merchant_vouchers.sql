CREATE TABLE merchant_credit (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid NOT NULL REFERENCES app_user(id),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    balance numeric(19,2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    UNIQUE (user_id, merchant_id)
);

ALTER TABLE voucher
    ADD COLUMN kind varchar(16) NOT NULL DEFAULT 'TOP_UP',
    ADD COLUMN merchant_id uuid REFERENCES merchant(id),
    ADD CHECK ((kind = 'TOP_UP' AND merchant_id IS NULL)
            OR (kind = 'MERCHANT' AND merchant_id IS NOT NULL));

ALTER TABLE ledger_account
    DROP CONSTRAINT ledger_account_check,
    ADD COLUMN merchant_credit_id uuid UNIQUE REFERENCES merchant_credit(id),
    ADD CHECK (num_nonnulls(wallet_id, system_code, merchant_credit_id) = 1);
