package com.example.backend.auth.service;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginAttempts {
    private static final int PAIR_LIMIT = 5;
    private static final int IP_LIMIT = 30;

    private final JdbcClient db;
    private final LoginService login;
    private final RefreshSessions sessions;

    public LoginAttempts(JdbcClient db, LoginService login, RefreshSessions sessions) {
        this.db = db;
        this.login = login;
        this.sessions = sessions;
    }

    @Transactional(noRollbackFor = {BadCredentialsException.class, Throttled.class})
    public RefreshSessions.Tokens signIn(String username, String password, String address) {
        // Serialize decisions for both limits on this address across all backend instances.
        db.sql("select true from pg_advisory_xact_lock(hashtextextended(?, 846321))")
                .param(address).query(Boolean.class).single();
        var keys = db.sql("""
                select sha256(convert_to(cast(? as text), 'UTF8')) as address_key,
                       sha256(convert_to(lower(cast(? as text)), 'UTF8')) as username_key
                """).param(address).param(username.strip()).query((rs, row) ->
                new Keys(rs.getBytes("address_key"), rs.getBytes("username_key"))).single();
        int retryAfter = db.sql("""
                select coalesce(ceil(extract(epoch from (
                           max(occurred_at)
                           + interval '15 minutes' - statement_timestamp()))), 0) as retry_after
                from login_event where address_key = :address and outcome = 'FAILURE'
                  and occurred_at > statement_timestamp() - interval '15 minutes'
                  and (ip_limit_reached or (pair_limit_reached and username_key = :name))
                """).param("name", keys.username).param("address", keys.address).query(Integer.class).single();
        if (retryAfter > 0) {
            record(keys, "THROTTLED");
            throw new Throttled(retryAfter);
        }
        try {
            var tokens = sessions.start(login.authenticate(username, password));
            record(keys, "SUCCESS");
            return tokens;
        } catch (BadCredentialsException invalid) {
            db.sql("""
                    insert into login_event(occurred_at, address_key, username_key, outcome, pair_limit_reached, ip_limit_reached)
                    select statement_timestamp(), :address, :name, 'FAILURE',
                           count(*) filter (where username_key = :name) + 1 >= :pairLimit, count(*) + 1 >= :ipLimit
                    from login_event where address_key = :address and outcome = 'FAILURE'
                      and occurred_at > statement_timestamp() - interval '15 minutes'
                    """).param("address", keys.address).param("name", keys.username)
                    .param("pairLimit", PAIR_LIMIT).param("ipLimit", IP_LIMIT).update();
            throw invalid;
        }
    }

    private void record(Keys keys, String outcome) {
        db.sql("insert into login_event(address_key, username_key, outcome) values (?, ?, ?)")
                .param(keys.address).param(keys.username).param(outcome).update();
    }

    private record Keys(byte[] address, byte[] username) {}

    public static class Throttled extends RuntimeException {
        private final int retryAfter;
        Throttled(int retryAfter) {
            this.retryAfter = retryAfter;
        }
        public int retryAfter() {
            return retryAfter;
        }
    }
}
