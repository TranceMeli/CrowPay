package com.example.backend.wallet;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
class CustomerActivityController {
    private final CustomerActivity activity;

    CustomerActivityController(CustomerActivity activity) {
        this.activity = activity;
    }

    @GetMapping("/api/v1/wallet/activity")
    ResponseEntity<CustomerActivity.Page> activity(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) CustomerActivity.Kind kind,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(activity.list(UUID.fromString(jwt.getSubject()), kind, from, to, page));
    }
}
