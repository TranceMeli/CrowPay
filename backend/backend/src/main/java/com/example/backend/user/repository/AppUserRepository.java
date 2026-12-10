package com.example.backend.user.repository;

import com.example.backend.user.entity.AppUser;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {
    @Query("select u from AppUser u where lower(u.username) = lower(?1)")
    Optional<AppUser> findByUsernameIgnoreCase(String username);

    @Query("select u from AppUser u where lower(u.email) = lower(?1)")
    Optional<AppUser> findByEmailIgnoreCase(String email);

    Optional<AppUser> findByPayflowId(UUID payflowId);

    boolean existsByPayflowIdAndCredentialVersionAndBlockedAtIsNull(UUID payflowId, long credentialVersion);
}
