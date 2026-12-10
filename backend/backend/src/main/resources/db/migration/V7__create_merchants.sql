CREATE TABLE merchant (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    name varchar(120) NOT NULL CHECK (name = btrim(name) AND name <> ''),
    status varchar(16) NOT NULL DEFAULT 'PENDING'
        CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    created_at timestamptz NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE TABLE merchant_membership (
    user_id uuid PRIMARY KEY REFERENCES app_user(id),
    merchant_id uuid NOT NULL REFERENCES merchant(id),
    role varchar(16) NOT NULL CHECK (role IN ('OWNER', 'MANAGER', 'EMPLOYEE'))
);

CREATE INDEX merchant_membership_merchant_idx ON merchant_membership(merchant_id);
