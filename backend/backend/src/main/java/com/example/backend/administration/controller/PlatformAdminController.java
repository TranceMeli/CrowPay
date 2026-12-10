package com.example.backend.administration.controller;

import com.example.backend.administration.service.PlatformAdministration;
import com.example.backend.administration.service.LedgerReconciliation;
import com.example.backend.payment.PaymentLimits;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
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
@RequestMapping("/api/v1/admin")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class PlatformAdminController {
    private final PlatformAdministration admin;
    private final LedgerReconciliation reconciliation;

    public PlatformAdminController(PlatformAdministration admin, LedgerReconciliation reconciliation) {
        this.admin = admin;
        this.reconciliation = reconciliation;
    }

    @GetMapping("/ledger-reconciliation")
    public ResponseEntity<LedgerReconciliation.Report> reconcile(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") @Min(0) int offset,
            @RequestParam(defaultValue = "false") boolean discrepanciesOnly) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reconciliation.report(actor(jwt), offset, discrepanciesOnly));
    }

    @GetMapping("/ledger-reconciliation/{kind}/{id}")
    public ResponseEntity<LedgerReconciliation.Detail> reconcileBalance(@AuthenticationPrincipal Jwt jwt,
            @PathVariable LedgerReconciliation.Kind kind, @PathVariable UUID id,
            @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(reconciliation.detail(actor(jwt), kind, id, offset));
    }

    @GetMapping("/overview/{section}")
    public ResponseEntity<List<Map<String, Object>>> list(@AuthenticationPrincipal Jwt jwt,
            @PathVariable PlatformAdministration.Section section, @RequestParam(defaultValue = "0") @Min(0) int offset) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(admin.list(actor(jwt), section, offset));
    }

    @PutMapping("/users/{id}/blocked")
    public ResponseEntity<Void> blockUser(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                         @Valid @RequestBody Block input) {
        admin.blockUser(actor(jwt), id, input.blocked());
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/merchants/{id}/blocked")
    public ResponseEntity<Void> blockMerchant(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id,
                                             @Valid @RequestBody Block input) {
        admin.blockMerchant(actor(jwt), id, input.blocked());
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/payment-limits")
    public ResponseEntity<Map<PaymentLimits.Kind, PaymentLimits.Limits>> limits(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(admin.limits(actor(jwt)));
    }

    @PutMapping("/payment-limits/{kind}")
    public ResponseEntity<Void> limits(@AuthenticationPrincipal Jwt jwt, @PathVariable PaymentLimits.Kind kind,
                                       @Valid @RequestBody LimitInput input) {
        admin.changeLimits(actor(jwt), kind, new PaymentLimits.Limits(input.single(), input.daily(), input.monthly()));
        return ResponseEntity.noContent().build();
    }

    private UUID actor(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    public record Block(@NotNull Boolean blocked) {}
    public record LimitInput(@NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal single,
                             @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal daily,
                             @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal monthly) {}
}
