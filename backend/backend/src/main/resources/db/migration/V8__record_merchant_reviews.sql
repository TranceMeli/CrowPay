CREATE TABLE merchant_review (
    merchant_id uuid PRIMARY KEY REFERENCES merchant(id),
    reviewer_id uuid NOT NULL REFERENCES app_user(id),
    decision varchar(16) NOT NULL CHECK (decision IN ('APPROVED', 'REJECTED')),
    reviewed_at timestamptz NOT NULL DEFAULT clock_timestamp()
);
