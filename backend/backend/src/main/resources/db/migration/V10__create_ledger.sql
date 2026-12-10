CREATE TABLE ledger_account (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    wallet_id uuid UNIQUE REFERENCES wallet(id) ON DELETE CASCADE,
    system_code varchar(40) UNIQUE,
    CHECK (num_nonnulls(wallet_id, system_code) = 1)
);

INSERT INTO ledger_account(wallet_id) SELECT id FROM wallet;
INSERT INTO ledger_account(system_code) VALUES ('SIMULATED_FUNDING');

CREATE FUNCTION create_wallet_ledger_account() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    INSERT INTO ledger_account(wallet_id) VALUES (NEW.id);
    RETURN NEW;
END;
$$;

CREATE TRIGGER wallet_ledger_account
    AFTER INSERT ON wallet FOR EACH ROW EXECUTE FUNCTION create_wallet_ledger_account();

CREATE TABLE ledger_transaction (
    id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    created_at timestamptz NOT NULL DEFAULT clock_timestamp()
);

CREATE TABLE ledger_entry (
    transaction_id uuid NOT NULL REFERENCES ledger_transaction(id),
    account_id uuid NOT NULL REFERENCES ledger_account(id),
    side varchar(6) NOT NULL CHECK (side IN ('DEBIT', 'CREDIT')),
    amount numeric(19,2) NOT NULL CHECK (amount > 0),
    PRIMARY KEY (transaction_id, side),
    UNIQUE (transaction_id, account_id)
);

CREATE INDEX ledger_entry_account_idx ON ledger_entry(account_id);

CREATE FUNCTION require_balanced_ledger_transaction() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    entry_count integer;
    net_amount numeric;
BEGIN
    SELECT count(*), sum(CASE side WHEN 'DEBIT' THEN amount ELSE -amount END)
        INTO entry_count, net_amount
        FROM ledger_entry WHERE transaction_id = NEW.id;
    IF entry_count <> 2 OR net_amount <> 0 THEN
        RAISE EXCEPTION 'Ledger transaction must contain an equal debit and credit'
            USING ERRCODE = '23514';
    END IF;
    RETURN NULL;
END;
$$;

-- Check at commit so the entries can be inserted after their transaction.
CREATE CONSTRAINT TRIGGER ledger_transaction_balanced
    AFTER INSERT ON ledger_transaction DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW EXECUTE FUNCTION require_balanced_ledger_transaction();

CREATE FUNCTION reject_ledger_history_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'Ledger history is append-only' USING ERRCODE = '23514';
END;
$$;

CREATE TRIGGER ledger_entry_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_entry
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_history_change();

CREATE TRIGGER ledger_transaction_immutable
    BEFORE UPDATE OR DELETE OR TRUNCATE ON ledger_transaction
    FOR EACH STATEMENT EXECUTE FUNCTION reject_ledger_history_change();
