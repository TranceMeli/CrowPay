package com.example.backend.wallet;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wallet/bank-account")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
class CustomerBankController {
    private final CustomerBankService bank;

    CustomerBankController(CustomerBankService bank) {
        this.bank = bank;
    }

    @GetMapping
    ResponseEntity<CustomerBankService.Account> account(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(bank.account(actor(jwt)));
    }

    @PostMapping("/verification")
    ResponseEntity<CustomerBankService.Challenge> verification(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(bank.startVerification(actor(jwt)));
    }

    @PostMapping("/confirmation")
    ResponseEntity<Void> confirm(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Confirmation input) {
        bank.confirm(actor(jwt), input.code());
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/transactions")
    ResponseEntity<CustomerBankService.Receipt> move(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Movement input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(bank.move(actor(jwt), input.requestId(), input.kind(), input.amount()));
    }

    private static UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    record Confirmation(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String code) {
        @Override public String toString() { return "CustomerBankConfirmation[redacted]"; }
    }
    record Movement(@NotNull UUID requestId, @NotNull CustomerBankService.Kind kind,
                    @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount) {}
}
