package com.example.backend.auth.controller;

import com.example.backend.auth.service.RegistrationService.IdentityAlreadyUsedException;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice(assignableTypes = RegistrationController.class)
public class RegistrationErrors {
    @ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public ApiError invalidRequest() {
        return new ApiError("INVALID_REGISTRATION", "Bitte prüfe die Registrierungsdaten.");
    }

    @ExceptionHandler(IdentityAlreadyUsedException.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError duplicateIdentity() {
        return new ApiError("IDENTITY_ALREADY_USED", "Benutzername oder E-Mail-Adresse ist bereits vergeben.");
    }

    public record ApiError(String code, String message) {}
}
