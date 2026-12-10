# Make your first payment and payout

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

You will confirm a split merchant payment, verify a fictional payout account, and find the payout in company history.

## Before you begin

Follow the [demo quickstart](../demo-quickstart.md) for startup, test accounts, voucher codes, and reset. The amounts below assume a fresh demo. Open [the CrowPay demo](http://127.0.0.1:5188) and use the shared demo password `CrowPayDemo!2026`.

## Walk through the payment and payout

1. Sign in as `demo-alex` and open **Wallet**. Check the €75 personal balance and €25 in Loop Meadow credit.
2. Open **Payment requests**, review the €30 Loop Meadow request, and select **Pay €30.00**. The receipt records €25 in Loop Meadow credit and €5 from the personal wallet. The personal balance is now €70.
3. Sign out and sign in as `demo-loop`. Open **Merchant**. The company wallet and all-time payment turnover both show €30. Under **Transaction history**, expand the incoming payment to see its references.
4. In **Simulated bank account and payouts**, enter the holder and IBAN from the fictional demo card and request a test code. Enter that code, verify the account, and simulate a €10 payout. The company balance falls to €20. Turnover remains €30.
5. In **Transaction history**, select **Simulated payouts** and apply the filter. Expand the €10 payout and compare its ledger reference with the payout confirmation.

## Result and next steps

You can now trace the customer payment and company payout back to their original receipts.

To try the administration flow, sign in as `demo-admin` and review Story Lantern. To try the voucher flow, sign in as `demo-alex` and use **Get a voucher**.

### Wallet and open request

![Alex's wallet with a €75 personal balance, €25 in Loop Meadow credit, and an open €30 payment request.](../screenshots/crowpay-demo-wallet.png)

### Payment review

![Loop Meadow payment review showing €25 in merchant credit, €5 from the personal wallet, and an estimated €70 personal balance after payment.](../screenshots/crowpay-demo-payment-review.png)

### Fictional bank account

![Merchant payout setup with a fictional business bank card, demo IBAN, and empty fields for the account holder and IBAN.](../screenshots/crowpay-demo-bank-card.png)

### Company transaction history

![Loop Meadow transaction history with a €30 customer payment and an expanded €10 simulated payout showing its ledger reference.](../screenshots/crowpay-demo-transaction-history.png)
