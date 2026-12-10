package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchant-payment-requests")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class MerchantPaymentRequestController {
    private final MerchantPaymentRequestService requests;

    public MerchantPaymentRequestController(MerchantPaymentRequestService requests) {
        this.requests = requests;
    }

    @PostMapping(consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, UUID> create(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Input input) {
        return Map.of("id", requests.create(UUID.fromString(jwt.getSubject()), input.customerId(),
                input.amount(), input.description().strip()));
    }

    @GetMapping("/me")
    public ResponseEntity<List<MerchantPaymentRequestService.RequestView>> inbox(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(requests.inbox(UUID.fromString(jwt.getSubject())));
    }

    @GetMapping("/sent")
    public ResponseEntity<List<MerchantPaymentRequestService.SentRequest>> sent(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(requests.sent(UUID.fromString(jwt.getSubject())));
    }

    @PostMapping("/{id}/confirm")
    public ResponseEntity<MerchantPaymentService.Receipt> confirm(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(requests.confirm(UUID.fromString(jwt.getSubject()), id));
    }

    @ExceptionHandler(LedgerPostingService.InsufficientFunds.class)
    public ResponseEntity<Map<String, String>> insufficientFunds() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("code", "INSUFFICIENT_FUNDS",
                "message", "The available merchant credit and personal wallet balance are insufficient."));
    }

    @PostMapping("/{id}/cancel")
    public ResponseEntity<Void> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        requests.cancel(UUID.fromString(jwt.getSubject()), id);
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler(MerchantPaymentRequestService.RequestConflict.class)
    public ResponseEntity<Map<String, String>> requestConflict(MerchantPaymentRequestService.RequestConflict conflict) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("code", conflict.code(), "message", conflict.getMessage()));
    }

    public record Input(@NotNull UUID customerId, @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount,
                        @NotBlank @Size(max = 160) @Pattern(regexp = "[^\\p{Cntrl}]+") String description) {}
}
