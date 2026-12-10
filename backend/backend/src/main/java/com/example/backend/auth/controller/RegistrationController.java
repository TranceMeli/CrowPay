package com.example.backend.auth.controller;

import com.example.backend.auth.dto.RegisterRequest;
import com.example.backend.auth.service.RegistrationService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
@RequestMapping("/api/v1/auth")
public class RegistrationController {
    private final RegistrationService registration;

    public RegistrationController(RegistrationService registration) {
        this.registration = registration;
    }

    @PostMapping(path = "/register", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public RegistrationResponse register(@Valid @RequestBody RegisterRequest request) {
        return new RegistrationResponse(registration.register(request));
    }

    public record RegistrationResponse(UUID payflowId) {}
}
