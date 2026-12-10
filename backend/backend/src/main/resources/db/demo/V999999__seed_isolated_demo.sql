DO $$
DECLARE
    demo_password constant text := '$argon2id$v=19$m=19456,t=2,p=1$ggjGrSPwcoqhcpIQDbscZQ$WkAh/lFdQve34sSAvildCIPI5+FvAJ+Dg70lnAUE3xs';
    customer uuid;
    recipient uuid;
    shop_owner uuid;
    applicant uuid;
    admin uuid;
    loop_meadow uuid;
    story_lantern uuid;
    restricted_credit uuid;
    funding_account uuid;
    opening record;
    posting uuid;
BEGIN
    INSERT INTO app_user(username, email, password_hash, email_verified_at)
    VALUES ('demo-alex', 'alex@crowpay.example', demo_password, now()) RETURNING id INTO customer;
    INSERT INTO app_user(username, email, password_hash, email_verified_at)
    VALUES ('demo-sam', 'sam@crowpay.example', demo_password, now()) RETURNING id INTO recipient;
    INSERT INTO app_user(username, email, password_hash, email_verified_at)
    VALUES ('demo-loop', 'loop@crowpay.example', demo_password, now()) RETURNING id INTO shop_owner;
    INSERT INTO app_user(username, email, password_hash, email_verified_at)
    VALUES ('demo-story', 'story@crowpay.example', demo_password, now()) RETURNING id INTO applicant;
    INSERT INTO app_user(username, email, password_hash, email_verified_at, role)
    VALUES ('demo-admin', 'admin@crowpay.example', demo_password, now(), 'ADMIN') RETURNING id INTO admin;

    INSERT INTO merchant(name, status) VALUES ('Loop Meadow', 'APPROVED') RETURNING id INTO loop_meadow;
    INSERT INTO merchant(name) VALUES ('Story Lantern') RETURNING id INTO story_lantern;
    INSERT INTO merchant_membership(user_id, merchant_id, role)
    VALUES (shop_owner, loop_meadow, 'OWNER'), (applicant, story_lantern, 'OWNER');
    INSERT INTO merchant_review(merchant_id, reviewer_id, decision) VALUES (loop_meadow, admin, 'APPROVED');

    INSERT INTO wallet(user_id, balance) VALUES (customer, 75), (recipient, 20), (shop_owner, 0), (applicant, 0);
    INSERT INTO wallet(merchant_id) VALUES (loop_meadow);
    INSERT INTO merchant_credit(user_id, merchant_id, balance)
    VALUES (customer, loop_meadow, 25) RETURNING id INTO restricted_credit;
    INSERT INTO ledger_account(merchant_credit_id) VALUES (restricted_credit);
    SELECT id INTO STRICT funding_account FROM ledger_account WHERE system_code = 'SIMULATED_FUNDING';

    FOR opening IN
        SELECT a.id, w.balance FROM ledger_account a JOIN wallet w ON w.id = a.wallet_id
        WHERE w.user_id IN (customer, recipient)
        UNION ALL
        SELECT a.id, c.balance FROM ledger_account a JOIN merchant_credit c ON c.id = a.merchant_credit_id
        WHERE c.id = restricted_credit
    LOOP
        INSERT INTO ledger_transaction DEFAULT VALUES RETURNING id INTO posting;
        INSERT INTO ledger_entry(transaction_id, account_id, side, amount)
        VALUES (posting, funding_account, 'DEBIT', opening.balance),
               (posting, opening.id, 'CREDIT', opening.balance);
    END LOOP;

    INSERT INTO merchant_payment_request(merchant_id, customer_id, created_by, amount, description)
    VALUES (loop_meadow, customer, shop_owner, 30, 'Loop Meadow monthly pass');

    INSERT INTO voucher(code_hash, amount, issued_by, expires_at, kind, merchant_id)
    VALUES (sha256(convert_to('CrowPayDemo-TopUp-00000000000001', 'UTF8')), 10, admin,
            now() + interval '30 days', 'TOP_UP', NULL),
           (sha256(convert_to('CrowPayDemo-LoopM-00000000000001', 'UTF8')), 25, admin,
            now() + interval '30 days', 'MERCHANT', loop_meadow);
END;
$$;
