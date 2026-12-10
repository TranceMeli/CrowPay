package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService.InsufficientFunds;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments/merchant")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class MerchantPaymentController {
    private final MerchantPaymentService payments;

    public MerchantPaymentController(MerchantPaymentService payments) {
        this.payments = payments;
    }

    @GetMapping("/shops")
    public List<MerchantPaymentService.Shop> shops() {
        return payments.shops();
    }

    @PostMapping(consumes = "application/json")
    public ResponseEntity<MerchantPaymentService.Receipt> pay(@AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") UUID request, @Valid @RequestBody Checkout input) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.pay(UUID.fromString(jwt.getSubject()), request, input.merchantId(), input.amount()));
    }

    @GetMapping("/history")
    public ResponseEntity<List<MerchantPaymentService.HistoryItem>> history(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(payments.history(UUID.fromString(jwt.getSubject())));
    }

    @ExceptionHandler(InsufficientFunds.class)
    public ResponseEntity<Map<String, String>> insufficientFunds() {
        return ResponseEntity.status(409).body(Map.of("code", "INSUFFICIENT_FUNDS",
                "message", "The available merchant credit and personal wallet balance are insufficient."));
    }

    public record Checkout(@NotNull UUID merchantId,
                           @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount) {}
}
