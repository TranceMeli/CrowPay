package com.example.backend.auth.controller;

import com.example.backend.auth.service.EmailVerificationService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.context.annotation.Profile;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@Profile({"local-mail", "test"})
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}", allowCredentials = "true")
@RequestMapping("/api/v1/auth/email-verification")
public class EmailVerificationController {
    private final EmailVerificationService verification;

    public EmailVerificationController(EmailVerificationService verification) {
        this.verification = verification;
    }

    @PostMapping("/request")
    public ResponseEntity<?> request(@AuthenticationPrincipal Jwt jwt) {
        Number version = jwt.getClaim("credential_version");
        var mail = verification.request(UUID.fromString(jwt.getSubject()), version.longValue());
        if (mail.isEmpty()) {
            return ResponseEntity.status(HttpStatus.CONFLICT)
                    .body(new RegistrationErrors.ApiError("VERIFICATION_UNAVAILABLE", "Verification is unavailable."));
        }
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(mail.get());
    }

    @PostMapping(path = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> confirm(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody Confirmation request) {
        Number version = jwt.getClaim("credential_version");
        if (!verification.confirm(UUID.fromString(jwt.getSubject()), version.longValue(), request.code())) {
            return invalidCode();
        }
        return ResponseEntity.noContent().build();
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<RegistrationErrors.ApiError> invalidCode() {
        return ResponseEntity.badRequest().body(new RegistrationErrors.ApiError(
                "INVALID_VERIFICATION_CODE", "Request a new verification code and try again."));
    }

    public record Confirmation(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String code) {
        @Override public String toString() { return "Confirmation[redacted]"; }
    }
}
