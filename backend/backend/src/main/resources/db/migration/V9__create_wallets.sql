CREATE TABLE wallet (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id uuid UNIQUE REFERENCES app_user(id) ON DELETE CASCADE,
    merchant_id uuid UNIQUE REFERENCES merchant(id) ON DELETE CASCADE,
    currency varchar(3) NOT NULL DEFAULT 'EUR' CHECK (currency = 'EUR'),
    balance numeric(19,2) NOT NULL DEFAULT 0 CHECK (balance >= 0),
    CHECK (num_nonnulls(user_id, merchant_id) = 1)
);

INSERT INTO wallet(user_id) SELECT id FROM app_user WHERE role = 'USER';
INSERT INTO wallet(merchant_id) SELECT id FROM merchant WHERE status = 'APPROVED';
