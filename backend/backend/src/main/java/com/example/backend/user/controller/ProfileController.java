package com.example.backend.user.controller;

import com.example.backend.user.entity.UserRole;
import com.example.backend.user.repository.AppUserRepository;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class ProfileController {
    private final AppUserRepository users;

    public ProfileController(AppUserRepository users) {
        this.users = users;
    }

    @GetMapping("/api/v1/users/me")
    public ResponseEntity<Profile> currentProfile(@AuthenticationPrincipal Jwt token) {
        var user = users.findByPayflowId(UUID.fromString(token.getSubject()))
                .filter(account -> account.getBlockedAt() == null)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
        var profile = new Profile(user.getUsername(), user.getEmail(), user.getPayflowId(),
                user.getRole(), user.getEmailVerifiedAt() != null);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(profile);
    }

    public record Profile(String username, String email, UUID payflowId, UserRole role, boolean emailVerified) {}
}
