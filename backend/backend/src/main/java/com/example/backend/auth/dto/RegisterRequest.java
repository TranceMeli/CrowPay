package com.example.backend.auth.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Pattern(regexp = "[A-Za-z0-9._-]{3,50}") String username,
        @NotBlank @Email @Size(max = 254) @Pattern(regexp = "[^\\p{Cntrl}]+") String email,
        @NotBlank @Size(min = 15, max = 128) String password) {

    public RegisterRequest {
        if (username != null) username = username.strip();
        if (email != null) email = email.strip();
    }

    @Override
    public String toString() {
        return "RegisterRequest[redacted]";
    }
}
