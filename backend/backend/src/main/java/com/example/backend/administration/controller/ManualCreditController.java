package com.example.backend.administration.controller;

import com.example.backend.administration.service.ManualCredit;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/manual-credits")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class ManualCreditController {
    private final ManualCredit credits;

    ManualCreditController(ManualCredit credits) {
        this.credits = credits;
    }

    @GetMapping("/recipient")
    ResponseEntity<ManualCredit.Recipient> recipient(@AuthenticationPrincipal Jwt jwt,
                                                       @RequestParam @NotBlank @Size(max = 50) String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(credits.find(UUID.fromString(jwt.getSubject()), query.strip()));
    }

    @PostMapping
    ResponseEntity<ManualCredit.Receipt> credit(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(credits.credit(
                UUID.fromString(jwt.getSubject()), input.requestId(), input.recipientId(), input.amount(), input.reason()));
    }

    record Input(@NotNull UUID requestId, @NotNull UUID recipientId,
                 @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
                 @NotBlank @Size(max = 160) @Pattern(regexp = "[^\\p{Cntrl}]+") String reason) {
        Input {
            if (reason != null) reason = reason.strip();
        }
    }
}
