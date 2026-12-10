package com.example.backend.merchant.controller;

import com.example.backend.merchant.service.MerchantService;
import com.example.backend.merchant.service.MerchantHistoryService;
import com.example.backend.merchant.service.MerchantService.MerchantView;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/merchants")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class MerchantController {
    private final MerchantService merchants;
    private final MerchantHistoryService history;

    public MerchantController(MerchantService merchants, MerchantHistoryService history) {
        this.merchants = merchants;
        this.history = history;
    }

    @PostMapping(consumes = "application/json")
    @ResponseStatus(HttpStatus.CREATED)
    public MerchantView register(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Registration input) {
        return merchants.register(UUID.fromString(jwt.getSubject()), input.name());
    }

    @GetMapping("/me")
    public ResponseEntity<?> current(@AuthenticationPrincipal Jwt jwt) {
        var merchant = merchants.current(UUID.fromString(jwt.getSubject()));
        if (merchant.isEmpty()) return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(new ApiError("NO_MERCHANT_MEMBERSHIP", "You do not belong to a merchant."));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(merchant.get());
    }

    @GetMapping("/me/overview")
    public ResponseEntity<MerchantService.MerchantOverview> overview(@AuthenticationPrincipal Jwt jwt) {
        return merchants.overview(UUID.fromString(jwt.getSubject()))
                .map(overview -> ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(overview))
                .orElseGet(() -> ResponseEntity.status(HttpStatus.FORBIDDEN)
                        .cacheControl(CacheControl.noStore()).build());
    }

    @GetMapping("/me/transactions")
    public ResponseEntity<MerchantHistoryService.Page> transactions(
            @AuthenticationPrincipal Jwt jwt,
            @RequestParam(required = false) MerchantHistoryService.Kind kind,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to,
            @RequestParam(defaultValue = "0") int page) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(history.history(UUID.fromString(jwt.getSubject()), kind, from, to, page));
    }

    @ExceptionHandler(MerchantService.MembershipUnavailable.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError conflict() {
        return new ApiError("MEMBERSHIP_UNAVAILABLE", "A merchant membership could not be created for this account.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalid() {
        return new ApiError("INVALID_MERCHANT", "Provide a company name of 1 to 120 characters.");
    }

    public record Registration(@NotBlank @Size(max = 120) @Pattern(regexp = "[^\\p{Cntrl}]+") String name) {
        public Registration {
            if (name != null) name = name.strip();
        }
    }

    public record ApiError(String code, String message) {}
}
