package com.example.backend.user;

import com.example.backend.user.entity.AppUser;
import com.example.backend.user.entity.UserRole;
import com.example.backend.user.repository.AppUserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class AppUserRepositoryTests {
    @Autowired
    AppUserRepository users;

    @Autowired
    EntityManager entityManager;

    @Test
    void savesUserAndFindsItByEachPublicIdentifier() {
        AppUser saved = users.saveAndFlush(new AppUser("Melanie", "Melanie@example.test", "$argon2id$testfixture"));
        assertThat(saved.getPayflowId()).isNotNull().isNotEqualTo(saved.getId());
        assertThat(saved.getCreatedAt()).isNotNull();
        entityManager.clear();

        AppUser loaded = users.findByPayflowId(saved.getPayflowId()).orElseThrow();
        assertThat(loaded.getId()).isEqualTo(saved.getId());
        assertThat(loaded.getRole()).isEqualTo(UserRole.USER);
        assertThat(loaded.getEmailVerifiedAt()).isNull();
        assertThat(loaded.getBlockedAt()).isNull();
        assertThat(users.findByUsernameIgnoreCase("MELANIE")).contains(loaded);
        assertThat(users.findByEmailIgnoreCase("melanie@EXAMPLE.test")).contains(loaded);
        assertThat(users.findByUsernameIgnoreCase("unknown")).isEmpty();
    }
}
