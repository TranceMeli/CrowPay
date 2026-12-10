CREATE TABLE peer_transfer (
    posting_id uuid PRIMARY KEY REFERENCES ledger_transaction(id),
    sender_id uuid NOT NULL REFERENCES app_user(id),
    recipient_id uuid NOT NULL REFERENCES app_user(id),
    request_id uuid NOT NULL,
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp(),
    UNIQUE (sender_id, request_id),
    CHECK (sender_id <> recipient_id)
);

CREATE INDEX peer_transfer_sender_time_idx ON peer_transfer(sender_id, created_at);
