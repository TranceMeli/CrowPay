-- The seed contains no peer transfers. Each original request has one retry.
WITH net AS (
    SELECT a.wallet_id, sum(CASE e.side WHEN 'CREDIT' THEN e.amount ELSE -e.amount END) AS amount
    FROM ledger_account a JOIN ledger_entry e ON e.account_id = a.id
    WHERE a.wallet_id IS NOT NULL GROUP BY a.wallet_id
)
SELECT (SELECT count(*) FROM peer_transfer) = 160
    AND (SELECT count(DISTINCT request_id) FROM peer_transfer WHERE amount = 0.01) = 160
    AND (SELECT balance FROM wallet w JOIN app_user u ON u.id = w.user_id WHERE username = 'demo-alex') = 73.40
    AND (SELECT balance FROM wallet w JOIN app_user u ON u.id = w.user_id WHERE username = 'demo-sam') = 21.60
    AND NOT EXISTS (SELECT 1 FROM wallet w LEFT JOIN net n ON n.wallet_id = w.id
                    WHERE w.balance IS DISTINCT FROM coalesce(n.amount, 0));
