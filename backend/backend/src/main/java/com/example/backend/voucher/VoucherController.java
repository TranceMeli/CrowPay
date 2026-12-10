package com.example.backend.voucher;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class VoucherController {
    private final VoucherService vouchers;

    public VoucherController(VoucherService vouchers) {
        this.vouchers = vouchers;
    }

    @PostMapping(path = "/api/v1/admin/vouchers", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<VoucherService.Issued>> issue(@AuthenticationPrincipal Jwt jwt,
                                                              @Valid @RequestBody Issue input) {
        var issued = vouchers.issue(UUID.fromString(jwt.getSubject()), input.amount(), input.quantity(),
                input.validDays(), input.kind(), input.merchantId());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(issued);
    }

    @PostMapping("/api/v1/admin/vouchers/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void block(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID id) {
        vouchers.block(UUID.fromString(jwt.getSubject()), id);
    }

    @PostMapping(path = "/api/v1/vouchers/simulated-purchases", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<VoucherService.Issued> simulatePurchase(@AuthenticationPrincipal Jwt jwt,
                                                                  @Valid @RequestBody SimulatedPurchase input) {
        var issued = vouchers.simulatePurchase(UUID.fromString(jwt.getSubject()), input.amount().intValueExact(),
                input.kind(), input.merchantId());
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(issued);
    }

    @PostMapping(path = "/api/v1/vouchers/redeem", consumes = MediaType.APPLICATION_JSON_VALUE)
    public VoucherService.Redemption redeem(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Redeem input) {
        return vouchers.redeem(UUID.fromString(jwt.getSubject()), input.code());
    }

    @GetMapping("/api/v1/vouchers/merchant-balances")
    public ResponseEntity<List<VoucherService.MerchantBalance>> balances(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(vouchers.merchantBalances(UUID.fromString(jwt.getSubject())));
    }

    public record Issue(@NotNull Integer amount, @NotNull Integer quantity, @NotNull Integer validDays,
                        VoucherService.Kind kind, UUID merchantId) {
        public Issue {
            if (kind == null) kind = VoucherService.Kind.TOP_UP;
        }
    }

    public record SimulatedPurchase(@NotNull @Digits(integer = 3, fraction = 0) BigDecimal amount,
                                    @NotNull VoucherService.Kind kind, UUID merchantId) {}

    public record Redeem(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String code) {
        public Redeem {
            if (code != null) code = code.strip();
        }
        @Override public String toString() { return "Redeem[redacted]"; }
    }
}
