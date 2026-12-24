package com.example.backend.payment;

import com.example.backend.ledger.LedgerPostingService;
import com.example.backend.support.WalletIntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.UUID;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.TEN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaymentFailureTests extends WalletIntegrationTest {
    @Autowired MerchantPaymentService payments;
    @Autowired MerchantPaymentRequestService requests;
    @Autowired PeerTransferService transfers;

    @Test
    void rejectsSelfTransfersAndChangedRecipientsWithoutMovingFundsTwice() {
        var sender = account("USER");
        var receiver = account("USER");
        var other = account("USER");
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), sender.wallet(), TEN);
        UUID key = UUID.randomUUID();
        reject(400, () -> transfers.send(sender.id(), key, sender.id(), ONE));
        transfers.send(sender.id(), key, receiver.id(), ONE);
        reject(409, () -> transfers.send(sender.id(), key, other.id(), ONE));
        assertBalance(sender.wallet(), "9");
        assertBalance(receiver.wallet(), "1");
        assertBalance(other.wallet(), "0");
    }

    @Test
    void checkoutRejectsExcessiveAmountsAndConflictingRetries() {
        var customer = account("USER");
        var store = shop(account("USER"));
        var other = shop(account("USER"));
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), customer.wallet(), TEN);
        UUID key = UUID.randomUUID();
        reject(422, () -> payments.pay(customer.id(), key, store.id(), new BigDecimal("500.01")));
        payments.pay(customer.id(), key, store.id(), ONE);
        reject(409, () -> payments.pay(customer.id(), key, other.id(), ONE));
        reject(409, () -> payments.pay(customer.id(), key, store.id(), TEN));
        assertThat(payments.history(customer.id())).hasSize(1);
        assertBalance(customer.wallet(), "9");
        assertBalance(store.wallet(), "1");
        assertBalance(other.wallet(), "0");
    }

    @Test
    void unfundedRequestStaysPendingAndDoesNotCreditTheMerchant() {
        var owner = account("USER");
        var store = shop(owner);
        var customer = account("USER");
        UUID request = requests.create(owner.id(), customer.id(), ONE, "Pending purchase");
        assertThatThrownBy(() -> requests.confirm(customer.id(), request))
                .isInstanceOf(LedgerPostingService.InsufficientFunds.class);
        assertThat(requests.inbox(customer.id()).getFirst().status())
                .isEqualTo(MerchantPaymentRequestService.Status.PENDING);
        assertThat(payments.history(customer.id())).isEmpty();
        assertBalance(store.wallet(), "0");
    }

    @Test
    void onlyIssuingMerchantCanCancelAndCancelledRequestsStayUnpaid() {
        var owner = account("USER");
        var store = shop(owner);
        var outsider = account("USER");
        shop(outsider);
        var buyer = account("USER");
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), buyer.wallet(), TEN);
        var request = requests.create(owner.id(), buyer.id(), ONE, "Cancelled purchase");
        reject(404, () -> requests.cancel(outsider.id(), request));
        requests.cancel(owner.id(), request);
        var cancelled = requests.sent(owner.id()).getFirst();
        assertThat(cancelled.cancelledAt()).isNotNull();
        requests.cancel(owner.id(), request);
        assertThat(requests.sent(owner.id()).getFirst()).isEqualTo(cancelled);
        assertThatThrownBy(() -> requests.confirm(buyer.id(), request))
                .isInstanceOfSatisfying(MerchantPaymentRequestService.RequestConflict.class,
                        ex -> assertThat(ex.code()).isEqualTo("REQUEST_CANCELLED"));
        assertBalance(buyer.wallet(), "10");
        assertBalance(store.wallet(), "0");
    }
}
