\set ON_ERROR_STOP on
SELECT pg_advisory_lock(8125178);
SELECT EXISTS (SELECT FROM pg_database WHERE datname = 'crowpay_demo') AS demo_exists,
       EXISTS (
           SELECT FROM pg_database WHERE datname = 'crowpay_demo'
           AND shobj_description(oid, 'pg_database') = 'CrowPay isolated local demo v1'
       ) AS demo_managed
\gset
\if :demo_exists
    \if :demo_managed
        \if :reset
            DROP DATABASE crowpay_demo;
        \else
            \echo CrowPay demo database already exists.
            \quit
        \endif
    \else
        DO $$ BEGIN
            RAISE EXCEPTION 'The existing crowpay_demo database is not managed by this script';
        END $$;
    \endif
\endif
CREATE DATABASE crowpay_demo TEMPLATE template0;
COMMENT ON DATABASE crowpay_demo IS 'CrowPay isolated local demo v1';
