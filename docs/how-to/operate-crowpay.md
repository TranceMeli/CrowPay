# Use CrowPay as a customer, merchant, or administrator

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

## Customer tasks

### Sign in and view balances

Enter your username and password on the sign-in screen. **Wallet** shows your personal CrowPay balance, merchant-specific credit, open payment requests, and recent activity in separate panels. Use **Account** to view your CrowPay ID or change your password.

Use the eye icon to hide or reveal wallet balances. **Add money** and **Withdraw** open the simulated bank panel with the corresponding action selected. On smaller screens, **Wallet**, **Send**, **Activity** and **Requests** appear along the bottom.

### Send a transfer

1. Open **Send** and search by exact username or CrowPay ID, or select a recent recipient under **Send again**.
2. Enter the amount and review the recipient and amount.
3. Confirm the transfer and check **Activity** for the receipt or transaction record.

### Pay a merchant

Open **Checkout** to pay an approved merchant, or open **Requests** to review and confirm an incoming request. Review the amount and funding sources before confirming. The receipt shows the actual amount charged to each balance.

## More customer, merchant, and admin tasks

- **Redeem a voucher.** In **Wallet**, open **Redeem a voucher**, enter the code, and submit it. Check the personal wallet or the matching merchant balance.
- **Get a simulated voucher.** In **Wallet → Get a voucher**, choose your personal CrowPay wallet or an available merchant, pick €10, €25, €50, or €100, and select **Simulate purchase**. Select **Copy code** to save the single-use code or **Use code in redemption form** to enter it. Redeem it within 30 days to increase the selected balance.
- **Request or cancel a payment.** As an approved merchant owner or manager, open **Payment requests**, enter the customer's CrowPay ID, amount, and description, and submit the request. Incoming and sent requests show **Pending**, **Completed**, or **Cancelled**. To cancel a pending request, find it under **Sent payment requests**, choose **Cancel request**, and confirm. The customer can still see the request after refreshing their incoming list. A completed request has already been paid and cannot be cancelled.
- **Apply as a merchant.** Open **Merchant**, enter the company name, and submit the application. After an administrator reviews it, select **Refresh merchant status**. Owners and managers of approved, active merchants can see the company wallet balance and the total amount of completed merchant payments. Turnover excludes incoming personal transfers and reflects all completed merchant payments, including the portion paid with merchant credit.
- **Simulate a merchant payout.** As the owner of an approved merchant, open **Merchant → Simulated bank account and payouts**. Enter the account holder and demo IBAN shown on the fictional bank card. Generate the test code, enter it, and select **Verify demo account**. Enter an amount up to the company wallet balance and select **Simulate payout**. CrowPay debits the company wallet, keeps payment turnover unchanged, and displays the ledger reference. The form accepts only the fictional card details.
- **Review company transactions.** As an owner or manager of an approved merchant, open **Merchant → Transaction history**. Filter by transaction type and optional start and end dates (UTC). Open any payment or payout to see the customer or fictional destination, amount, and booking references. Date filters include both selected days.
- **Review a merchant application.** As a platform administrator, open **Administration** and review the pending applications. Use `demo-admin` to review Story Lantern in the demo.
- **Check balances against the ledger.** Open **Administration → Ledger reconciliation** and select **Run ledger check**. Read the report totals and select **Discrepancies only** to show balances that need review. Select **Inspect** beside a balance to compare the saved amount, ledger total, and difference. The detail view also lists the underlying entries. Select **Back to balances** to return to the same filtered list. The check makes no adjustments.
- **Credit a personal wallet manually.** Open **Administration → Manual credit**. Enter the customer's exact username or CrowPay ID, the EUR amount, and a reason. Select **Review credit**, check the recipient and amount, and confirm. Use the ledger reference in the receipt to trace the credit. **Records → Audit** records who credited the wallet, the recipient, and the reason.
- **Reset the demo.** Stop the demo backend, run `./scripts/demo.ps1 -Reset` from the project root, then restart the backend with the demo profile. See the [demo quickstart](../demo-quickstart.md).

## Use the simulated personal bank account

1. Sign in with a customer account and open **Wallet → Simulated personal bank account**.
2. Select **Generate bank test code**, enter the displayed code, and select **Verify personal bank account**.
3. Choose a deposit or withdrawal, enter an amount, and select **Simulate bank transaction**. Withdrawals require sufficient personal funds.
4. Open **Personal bank transaction history** in the account panel to find the transaction amount, time, and ledger reference.
- **Find a personal transaction.** Open **Activity**, select a transaction type or an inclusive UTC date range, and select **Apply filters**. Expand a transaction to compare its amount, source or destination, and booking references. Merchant payment details show how much came from the personal wallet and merchant credit. Open **Merchant** for company transactions.
