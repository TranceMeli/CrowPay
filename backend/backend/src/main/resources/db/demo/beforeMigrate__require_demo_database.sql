DO $$
BEGIN
    IF current_database() <> 'crowpay_demo'
        OR shobj_description((SELECT oid FROM pg_database WHERE datname = current_database()), 'pg_database')
            IS DISTINCT FROM 'CrowPay isolated local demo v1' THEN
        RAISE EXCEPTION 'Demo fixtures require the database managed by scripts/demo.ps1';
    END IF;
END;
$$;
