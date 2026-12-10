package com.example.backend.merchant.controller;

import com.example.backend.merchant.service.MerchantPayoutService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchants/me")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class MerchantPayoutController {
    private final MerchantPayoutService payouts;

    public MerchantPayoutController(MerchantPayoutService payouts) {
        this.payouts = payouts;
    }

    @GetMapping("/payout-account")
    public ResponseEntity<MerchantPayoutService.Account> account(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payouts.account(actor(jwt)));
    }

    @PostMapping(path = "/payout-account/verification", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MerchantPayoutService.Challenge> verification(@AuthenticationPrincipal Jwt jwt,
                                                                       @Valid @RequestBody BankDetails input) {
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(payouts.startVerification(actor(jwt), input.accountHolder(), input.iban()));
    }

    @PostMapping(path = "/payout-account/confirmation", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MerchantPayoutService.Account> confirm(@AuthenticationPrincipal Jwt jwt,
                                                                @Valid @RequestBody Confirmation input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(payouts.confirm(actor(jwt), input.code()));
    }

    @PostMapping(path = "/payouts", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<MerchantPayoutService.Receipt> payout(@AuthenticationPrincipal Jwt jwt,
                                                               @Valid @RequestBody Payout input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payouts.payOut(actor(jwt), input.requestId(), input.amount()));
    }

    private static UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public record BankDetails(@NotBlank @Size(max = 80) String accountHolder,
                              @NotBlank @Size(max = 40) String iban) {
        @Override public String toString() { return "DemoBankDetails[redacted]"; }
    }
    public record Confirmation(@NotNull @Pattern(regexp = "[0-9a-f]{8}") String code) {
        @Override public String toString() { return "PayoutConfirmation[redacted]"; }
    }
    public record Payout(@NotNull UUID requestId, @NotNull @Positive @Digits(integer = 17, fraction = 2)
                         BigDecimal amount) {}
}
