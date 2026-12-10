package com.example.backend.ledger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.transaction.TestTransaction;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class LedgerPostingTests {
    @Autowired JdbcClient db;
    @Autowired LedgerPostingService postings;

    @Test
    void postsOnceAndUpdatesBothWallets() {
        UUID source = wallet();
        UUID destination = wallet();
        UUID funding = UUID.randomUUID();
        UUID transfer = UUID.randomUUID();

        postings.creditFromSimulatedFunding(funding, source, new BigDecimal("25"));
        postings.creditFromSimulatedFunding(funding, source, new BigDecimal("25.00"));
        postings.transfer(transfer, source, destination, new BigDecimal("7.50"));
        postings.transfer(transfer, source, destination, new BigDecimal("7.50"));
        db.sql("set constraints ledger_transaction_balanced immediate").update();

        assertThat(balance(source)).isEqualByComparingTo("17.50");
        assertThat(balance(destination)).isEqualByComparingTo("7.50");
        assertThat(db.sql("select count(*) from ledger_entry where transaction_id in (?, ?)")
                .param(funding).param(transfer).query(Integer.class).single()).isEqualTo(4);
        assertThatThrownBy(() -> postings.transfer(transfer, source, destination, new BigDecimal("8.00")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rollsBackAnUnfundedTransfer() {
        UUID source = wallet();
        UUID destination = wallet();
        UUID posting = UUID.randomUUID();
        assertThatThrownBy(() -> postings.transfer(posting, source, destination, BigDecimal.ONE))
                .isInstanceOf(IllegalStateException.class).hasMessage("Insufficient wallet funds.");

        TestTransaction.end();
        assertThat(db.sql("select count(*) from ledger_transaction where id = ?")
                .param(posting).query(Integer.class).single()).isZero();
    }

    private UUID wallet() {
        String name = "Ledger-" + UUID.randomUUID();
        UUID user = db.sql("""
                insert into app_user(username, email, password_hash) values (?, ?, '$argon2id$fixture') returning id
                """).param(name).param(name + "@example.test").query(UUID.class).single();
        return db.sql("insert into wallet(user_id) values (?) returning id").param(user).query(UUID.class).single();
    }

    private BigDecimal balance(UUID wallet) {
        return db.sql("select balance from wallet where id = ?").param(wallet).query(BigDecimal.class).single();
    }
}
