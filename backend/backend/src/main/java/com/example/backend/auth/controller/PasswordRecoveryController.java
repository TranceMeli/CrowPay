package com.example.backend.auth.controller;

import com.example.backend.auth.service.PasswordRecoveryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestController
@Profile({"local-mail", "test"})
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}", allowCredentials = "true")
@RequestMapping(path = "/api/v1/auth/password-reset", consumes = MediaType.APPLICATION_JSON_VALUE)
public class PasswordRecoveryController {
    private final PasswordRecoveryService recovery;

    public PasswordRecoveryController(PasswordRecoveryService recovery) {
        this.recovery = recovery;
    }

    @PostMapping("/request")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void request(@Valid @RequestBody Address input) {
        recovery.request(input.email());
    }

    @PostMapping("/confirm")
    public ResponseEntity<?> confirm(@Valid @RequestBody Reset input) {
        if (recovery.confirm(input.code(), input.newPassword())) return ResponseEntity.noContent().build();
        return invalid();
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<RegistrationErrors.ApiError> invalid() {
        return ResponseEntity.badRequest().body(new RegistrationErrors.ApiError(
                "INVALID_PASSWORD_RESET", "Check your input or request a new recovery code."));
    }

    public record Address(@NotBlank @Email @Size(max = 254) @Pattern(regexp = "[^\\p{Cntrl}]+") String email) {}
    public record Reset(@NotNull @Pattern(regexp = "[A-Za-z0-9_-]{32}") String code,
                        @NotBlank @Size(min = 15, max = 128) String newPassword) {
        @Override public String toString() { return "Reset[redacted]"; }
    }
}
