package com.example.backend.administration.controller;

import com.example.backend.administration.service.MerchantReviewService;
import com.example.backend.administration.service.MerchantReviewService.*;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/merchants")
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class MerchantReviewController {
    private final MerchantReviewService reviews;

    public MerchantReviewController(MerchantReviewService reviews) {
        this.reviews = reviews;
    }

    @GetMapping("/pending")
    public List<Application> pending(@AuthenticationPrincipal Jwt jwt) {
        return reviews.pending(UUID.fromString(jwt.getSubject()));
    }

    @PostMapping("/{id}/approve")
    public Review approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return reviews.decide(UUID.fromString(jwt.getSubject()), id, Decision.APPROVED);
    }

    @PostMapping("/{id}/reject")
    public Review reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return reviews.decide(UUID.fromString(jwt.getSubject()), id, Decision.REJECTED);
    }

    @ExceptionHandler(UnknownMerchant.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public ApiError missing() {
        return new ApiError("MERCHANT_NOT_FOUND", "Merchant not found.");
    }

    @ExceptionHandler(AlreadyReviewed.class)
    @ResponseStatus(HttpStatus.CONFLICT)
    public ApiError decided() {
        return new ApiError("MERCHANT_ALREADY_REVIEWED", "The application has already been reviewed.");
    }

    public record ApiError(String code, String message) {}
}
