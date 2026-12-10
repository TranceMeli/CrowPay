package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService.InsufficientFunds;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

@RestController
@CrossOrigin(origins = "${crowpay.frontend-origin:http://localhost:5178}")
public class PeerTransferController {
    private final PeerTransferService transfers;

    public PeerTransferController(PeerTransferService transfers) {
        this.transfers = transfers;
    }

    @PostMapping(path = "/api/v1/payments/p2p", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PeerTransferService.Receipt> send(
            @AuthenticationPrincipal Jwt jwt,
            @RequestHeader("Idempotency-Key") UUID requestId,
            @Valid @RequestBody TransferRequest input) {
        var receipt = transfers.send(UUID.fromString(jwt.getSubject()), requestId, input.recipientId(), input.amount());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(receipt);
    }

    @GetMapping("/api/v1/payments/p2p")
    public ResponseEntity<List<PeerTransferService.HistoryEntry>> history(@AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(transfers.history(UUID.fromString(jwt.getSubject())));
    }

    @GetMapping("/api/v1/payments/p2p/recipient")
    public ResponseEntity<PeerTransferService.Recipient> recipient(@AuthenticationPrincipal Jwt jwt,
            @RequestParam @jakarta.validation.constraints.Size(min = 1, max = 50) String query) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(transfers.recipient(UUID.fromString(jwt.getSubject()), query.strip()));
    }

    @ExceptionHandler(InsufficientFunds.class)
    public ResponseEntity<TransferError> insufficientFunds() {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(new TransferError(
                "INSUFFICIENT_FUNDS", "Your personal wallet has insufficient funds."));
    }

    public record TransferRequest(@NotNull UUID recipientId,
                                  @NotNull @Positive @Digits(integer = 17, fraction = 2) BigDecimal amount) {}
    public record TransferError(String code, String message) {}
}
