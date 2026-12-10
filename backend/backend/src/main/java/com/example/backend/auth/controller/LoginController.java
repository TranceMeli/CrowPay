package com.example.backend.auth.controller;

import com.example.backend.auth.service.LoginService;
import com.example.backend.auth.service.LoginAttempts;
import com.example.backend.auth.service.PasswordChangeService;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import com.example.backend.auth.service.RefreshSessions;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.security.web.csrf.CsrfToken;
import java.time.Duration;
import java.time.Instant;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}", allowCredentials = "true")
@RequestMapping("/api/v1/auth")
public class LoginController {
    private final LoginAttempts attempts;
    private final RefreshSessions sessions;
    private final PasswordChangeService passwordChanges;
    private final boolean secureCookie;
    private static final String COOKIE = "payflow_refresh";

    public LoginController(LoginAttempts attempts, RefreshSessions sessions, PasswordChangeService passwordChanges,
                           @Value("${payflow.auth.secure-cookie:true}") boolean secureCookie) {
        this.attempts = attempts;
        this.sessions = sessions;
        this.passwordChanges = passwordChanges;
        this.secureCookie = secureCookie;
    }

    @GetMapping("/csrf")
    public ResponseEntity<CsrfResponse> csrf(CsrfToken csrf) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new CsrfResponse(csrf.getHeaderName(), csrf.getToken()));
    }

    public record CsrfResponse(String headerName, String token) {}

    @PostMapping(path = "/login", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TokenResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return tokens(attempts.signIn(request.username(), request.password(), http.getRemoteAddr()));
    }

    @ExceptionHandler(LoginAttempts.Throttled.class)
    public ResponseEntity<RegistrationErrors.ApiError> throttled(LoginAttempts.Throttled limit) {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .header(HttpHeaders.RETRY_AFTER, Integer.toString(limit.retryAfter()))
                .body(new RegistrationErrors.ApiError("LOGIN_THROTTLED", "Please try again later."));
    }

    @PostMapping("/refresh")
    public ResponseEntity<?> refresh(@CookieValue(name = COOKIE, required = false) String secret) {
        var rotated = sessions.rotate(secret);
        if (rotated.isPresent()) return tokens(rotated.get());
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED).cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO))
                .body(new RegistrationErrors.ApiError("INVALID_REFRESH", "Sign in again."));
    }

    @PostMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> changePassword(@AuthenticationPrincipal Jwt jwt,
                                            @Valid @RequestBody PasswordChangeRequest request) {
        if (request.currentPassword().equals(request.newPassword())) {
            return ResponseEntity.badRequest().body(invalidPasswordChange());
        }
        Number version = jwt.getClaim("credential_version");
        passwordChanges.change(UUID.fromString(jwt.getSubject()), version.longValue(),
                request.currentPassword(), request.newPassword());
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    public record PasswordChangeRequest(@NotBlank @Size(max = 128) String currentPassword,
                                        @NotBlank @Size(min = 15, max = 128) String newPassword) {
        @Override public String toString() { return "PasswordChangeRequest[redacted]"; }
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(@CookieValue(name = COOKIE, required = false) String secret) {
        sessions.revoke(secret);
        return ResponseEntity.noContent().header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO)).build();
    }

    private ResponseEntity<TokenResponse> tokens(RefreshSessions.Tokens tokens) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.SET_COOKIE, cookie(tokens.refresh(), Duration.between(Instant.now(), tokens.expires())))
                .body(new TokenResponse(tokens.access(), "Bearer", LoginService.TOKEN_LIFETIME.toSeconds()));
    }

    private String cookie(String value, Duration lifetime) {
        return ResponseCookie.from(COOKIE, value).httpOnly(true).secure(secureCookie)
                .sameSite("Strict").path("/api/v1/auth").maxAge(lifetime).build().toString();
    }

    @ExceptionHandler(BadCredentialsException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public RegistrationErrors.ApiError unauthorized() {
        return new RegistrationErrors.ApiError("INVALID_CREDENTIALS", "Invalid username or password.");
    }

    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public RegistrationErrors.ApiError invalidRequest(HttpServletRequest request) {
        if (request.getRequestURI().endsWith("/password")) return invalidPasswordChange();
        return new RegistrationErrors.ApiError("INVALID_LOGIN", "Check the login request.");
    }

    private RegistrationErrors.ApiError invalidPasswordChange() {
        return new RegistrationErrors.ApiError("INVALID_PASSWORD_CHANGE",
                "Provide the current password and a different new password of 15 to 128 characters.");
    }

    public record LoginRequest(@NotBlank @Size(max = 50) String username,
                               @NotBlank @Size(max = 128) String password) {
        @Override public String toString() { return "LoginRequest[redacted]"; }
    }

    public record TokenResponse(String accessToken, String tokenType, long expiresIn) {
        @Override public String toString() { return "TokenResponse[redacted]"; }
    }
}
