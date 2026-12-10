package com.example.backend.auth.service;

import com.example.backend.auth.dto.RegisterRequest;
import com.example.backend.user.entity.AppUser;
import com.example.backend.user.repository.AppUserRepository;
import com.example.backend.wallet.WalletService;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
public class RegistrationService {
    private final AppUserRepository users;
    private final Argon2PasswordEncoder passwords;
    private final WalletService wallets;

    public RegistrationService(AppUserRepository users, Argon2PasswordEncoder passwords, WalletService wallets) {
        this.users = users;
        this.passwords = passwords;
        this.wallets = wallets;
    }

    @Transactional
    public UUID register(RegisterRequest request) {
        var user = new AppUser(request.username(), request.email(), passwords.encode(request.password()));
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException failure) {
            if (failure.getMostSpecificCause() instanceof PSQLException postgres
                    && "23505".equals(postgres.getSQLState()) && postgres.getServerErrorMessage() != null) {
                String constraint = postgres.getServerErrorMessage().getConstraint();
                if ("app_user_email_ci_key".equals(constraint) || "app_user_username_ci_key".equals(constraint)) {
                    throw new IdentityAlreadyUsedException();
                }
            }
            throw failure;
        }
        wallets.createPersonalWallet(user.getId());
        return user.getPayflowId();
    }

    public static class IdentityAlreadyUsedException extends RuntimeException {
    }
}
