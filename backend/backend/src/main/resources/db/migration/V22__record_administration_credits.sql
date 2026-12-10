CREATE TABLE administration_credit (
    administrator_id uuid NOT NULL REFERENCES app_user(id),
    request_id uuid NOT NULL,
    recipient_id uuid NOT NULL REFERENCES app_user(payflow_id),
    posting_id uuid NOT NULL UNIQUE REFERENCES ledger_transaction(id),
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    reason varchar(160) NOT NULL CHECK (btrim(reason) <> ''),
    PRIMARY KEY (administrator_id, request_id)
);
