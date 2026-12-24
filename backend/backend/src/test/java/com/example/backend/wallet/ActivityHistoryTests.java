package com.example.backend.wallet;

import com.example.backend.administration.service.ManualCredit;
import com.example.backend.merchant.service.MerchantHistoryService;
import com.example.backend.payment.MerchantPaymentRequestService;
import com.example.backend.payment.MerchantPaymentService;
import com.example.backend.payment.PeerTransferService;
import com.example.backend.support.WalletIntegrationTest;
import com.example.backend.voucher.VoucherService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;

import static java.math.BigDecimal.ONE;
import static java.math.BigDecimal.TEN;
import static org.assertj.core.api.Assertions.assertThat;

class ActivityHistoryTests extends WalletIntegrationTest {
    @Autowired CustomerActivity activity;
    @Autowired MerchantHistoryService history;
    @Autowired MerchantPaymentRequestService requests;
    @Autowired MerchantPaymentService payments;
    @Autowired PeerTransferService transfers;
    @Autowired ManualCredit credits;
    @Autowired VoucherService vouchers;
    @Autowired CustomerBankService bank;

    @Test
    void splitPaymentHasMatchingReferencesInBothHistories() {
        var owner = account("USER");
        var shop = shop(owner);
        var buyer = account("USER");
        var admin = account("ADMIN");
        var voucher = vouchers.issue(admin.id(), 10, 1, 30, VoucherService.Kind.MERCHANT, shop.id()).getFirst();
        var redeemed = vouchers.redeem(buyer.id(), voucher.code());
        credits.credit(admin.id(), UUID.randomUUID(), buyer.id(), TEN, "Wallet funding");
        var request = requests.create(owner.id(), buyer.id(), TEN.add(ONE), "Monthly pass");
        var receipt = requests.confirm(buyer.id(), request);
        var purchases = activity.list(buyer.id(), CustomerActivity.Kind.PAYMENT, null, null, 0).entries();
        assertThat(purchases).hasSize(1);
        var purchase = purchases.getFirst();
        assertThat(purchase.reference()).isEqualTo(receipt.paymentId());
        assertThat(purchase.merchantCredit()).isEqualTo("10.00");
        assertThat(purchase.walletAmount()).isEqualTo("1.00");
        assertThat(purchase.walletPostingId()).isNotNull().isNotEqualTo(purchase.restrictedPostingId());
        assertThat(purchase.restrictedPostingId()).isNotNull();
        var date = purchase.createdAt().atZone(ZoneOffset.UTC).toLocalDate();
        assertThat(history.history(owner.id(), MerchantHistoryService.Kind.PAYMENT, date, date, 0).entries())
                .singleElement().satisfies(sale -> {
                    assertThat(sale.reference()).isEqualTo(purchase.reference());
                    assertThat(sale.walletPostingId()).isEqualTo(purchase.walletPostingId());
                    assertThat(sale.restrictedPostingId()).isEqualTo(purchase.restrictedPostingId());
                    assertThat(sale.counterparty()).isEqualTo(buyer.name());
                    assertThat(sale.description()).isEqualTo("Monthly pass");
                });
        assertThat(activity.list(buyer.id(), CustomerActivity.Kind.VOUCHER, null, null, 0).entries())
                .extracting(CustomerActivity.Entry::reference).containsExactly(redeemed.postingId());
        assertThat(history.history(owner.id(), null, date.plusDays(1), null, 0).entries()).isEmpty();
        reject(403, () -> history.history(buyer.id(), null, null, null, 0));
    }

    @Test
    void isolatesTransferDirectionsBankMovementsAndPrivateCreditReasons() {
        var sender = account("USER");
        var receiver = account("USER");
        var admin = account("ADMIN");
        var credit = credits.credit(admin.id(), UUID.randomUUID(), sender.id(), TEN, "Private case notes");
        var payment = transfers.send(sender.id(), UUID.randomUUID(), receiver.id(), ONE);
        bank.confirm(sender.id(), bank.startVerification(sender.id()).code());
        var deposit = bank.move(sender.id(), UUID.randomUUID(), CustomerBankService.Kind.DEPOSIT, ONE);
        assertThat(activity.list(sender.id(), null, null, null, 0).entries())
                .extracting(CustomerActivity.Entry::reference)
                .containsExactlyInAnyOrder(credit.postingId(), payment.postingId(), deposit.postingId());
        assertThat(activity.list(sender.id(), CustomerActivity.Kind.ADMIN_CREDIT, null, null, 0).entries())
                .singleElement().satisfies(entry -> assertThat(entry.description()).isNull());
        assertThat(activity.list(sender.id(), CustomerActivity.Kind.BANK, null, null, 0).entries())
                .extracting(CustomerActivity.Entry::direction).containsExactly("INCOMING");
        assertThat(activity.list(sender.id(), CustomerActivity.Kind.TRANSFER, null, null, 0).entries())
                .extracting(CustomerActivity.Entry::direction).containsExactly("OUTGOING");
        assertThat(activity.list(receiver.id(), null, null, null, 0).entries()).singleElement().satisfies(entry -> {
            assertThat(entry.direction()).isEqualTo("INCOMING");
            assertThat(entry.counterparty()).isEqualTo(sender.name());
            assertThat(entry.reference()).isEqualTo(payment.postingId());
        });
        assertThat(activity.list(admin.id(), null, null, null, 0).entries()).isEmpty();
    }

    @Test
    void pagesTwentySixSalesWithoutRepeatingOrLosingReferences() {
        var owner = account("USER");
        var shop = shop(owner);
        var buyer = account("USER");
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), buyer.wallet(), TEN.multiply(TEN));
        var ids = new java.util.HashSet<UUID>();
        for (int i = 0; i < 26; i++) {
            ids.add(payments.pay(buyer.id(), UUID.randomUUID(), shop.id(), ONE).paymentId());
        }
        var first = activity.list(buyer.id(), null, null, null, 0);
        var last = activity.list(buyer.id(), null, null, null, 1);
        assertThat(first.hasMore()).isTrue();
        assertThat(first.entries()).hasSize(25);
        assertThat(last.hasMore()).isFalse();
        assertThat(last.entries()).hasSize(1);
        var sales = history.history(owner.id(), null, null, null, 0);
        var tail = history.history(owner.id(), null, null, null, 1);
        assertThat(sales.hasMore()).isTrue();
        assertThat(tail.hasMore()).isFalse();
        assertThat(sales.entries()).extracting(MerchantHistoryService.Entry::reference)
                .containsExactlyElementsOf(first.entries().stream().map(CustomerActivity.Entry::reference).toList());
        assertThat(tail.entries()).extracting(MerchantHistoryService.Entry::reference)
                .containsExactly(last.entries().getFirst().reference());
        assertThat(java.util.stream.Stream.concat(first.entries().stream(), last.entries().stream())
                .map(CustomerActivity.Entry::reference).toList()).containsExactlyInAnyOrderElementsOf(ids);
    }

    @Test
    void includesTheEntireUtcDayButExcludesTheNextMidnight() {
        var sender = account("USER");
        var receiver = account("USER");
        ledger.creditFromSimulatedFunding(UUID.randomUUID(), sender.wallet(), TEN);
        var start = transfers.send(sender.id(), UUID.randomUUID(), receiver.id(), ONE);
        var end = transfers.send(sender.id(), UUID.randomUUID(), receiver.id(), ONE);
        var next = transfers.send(sender.id(), UUID.randomUUID(), receiver.id(), ONE);
        LocalDate day = LocalDate.of(2026, 3, 29);
        var midnight = day.atStartOfDay().atOffset(ZoneOffset.UTC);
        String update = "update peer_transfer set created_at = ? where posting_id = ?";
        db.sql(update).param(midnight).param(start.postingId()).update();
        db.sql(update).param(midnight.plusDays(1).minusSeconds(1)).param(end.postingId()).update();
        db.sql(update).param(midnight.plusDays(1)).param(next.postingId()).update();
        assertThat(activity.list(receiver.id(), CustomerActivity.Kind.TRANSFER, day, day, 0).entries())
                .extracting(CustomerActivity.Entry::reference).containsExactly(end.postingId(), start.postingId());
    }

    @Test
    void rejectsInvalidDatesAndPageNumbers() {
        var user = account("USER");
        LocalDate day = LocalDate.of(2026, 5, 1);
        reject(400, () -> activity.list(user.id(), null, day, day.minusDays(1), 0));
        reject(400, () -> activity.list(user.id(), null, null, null, -1));
        reject(400, () -> activity.list(user.id(), null, day.withYear(0), null, 0));
        reject(400, () -> history.history(user.id(), null, day, day.minusDays(1), 0));
        reject(400, () -> history.history(user.id(), null, null, null, Integer.MAX_VALUE));
        reject(400, () -> history.history(user.id(), null, null, day.withYear(10000), 0));
    }
}
