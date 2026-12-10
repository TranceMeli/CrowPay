package com.example.backend.wallet;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class WalletController {
    private final WalletService wallets;

    public WalletController(WalletService wallets) {
        this.wallets = wallets;
    }

    @GetMapping("/api/v1/wallet")
    public ResponseEntity<WalletService.Balance> personalWallet(@AuthenticationPrincipal Jwt jwt) {
        return wallets.personalBalance(UUID.fromString(jwt.getSubject()))
                .map(balance -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(balance))
                .orElseGet(() -> ResponseEntity.notFound().cacheControl(CacheControl.noStore()).build());
    }
}
