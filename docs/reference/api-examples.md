# API request and outcome examples

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

Paths are relative to `/api/v1`. The examples describe representative inputs and successful outcomes. Replace placeholder codes and UUIDs with values from your local instance. Use the [OpenAPI contract](../openapi.yaml) for full request and response schemas, headers, and authentication.

| Request | Example input | Expected outcome |
| --- | --- | --- |
| `GET /auth/csrf` | — | `200` · CSRF header name and token, plus the CSRF cookie |
| `POST /auth/register` | `{"username":"ExampleUser","email":"user@example.test","password":"Example passphrase only!"}` | `201` · New public account ID |
| `POST /auth/login` | `{"username":"demo-alex","password":"CrowPayDemo!2026"}` and CSRF proof | `200` · Access token and refresh cookie |
| `POST /auth/refresh` | Refresh cookie and CSRF proof | `200` · New access token and rotated refresh cookie |
| `POST /auth/logout` | Session cookies and CSRF proof | `204` · Empty body |
| `POST /auth/password` | `{"currentPassword":"Current demo passphrase!","newPassword":"Another demo passphrase!"}` | `204` · Empty body |
| `POST /auth/password-reset/request` | `{"email":"user@example.test"}` | `202` · Empty body |
| `POST /auth/password-reset/confirm` | Recovery code and `newPassword` | `204` · Empty body |
| `POST /auth/email-verification/request` | — | `200` · Local simulation recipient and verification code |
| `POST /auth/email-verification/confirm` | `{"code":"<verification-code>"}` | `204` · Empty body |
| `GET /users/me` | — | `200` · Account ID, username, email, role, and verification flag |
| `GET /wallet` | — | `200` · `{"currency":"EUR","balance":"75.00"}` for fresh demo Alex |
| `GET /wallet/activity` | `?kind=ADMIN_CREDIT&page=0` | `200` · Paginated personal credits with ledger references |
| `GET /wallet/bank-account` | — | `200` · Fictional account status and the latest bank transactions |
| `POST /wallet/bank-account/verification` | No body | `201` · Demo verification code |
| `POST /wallet/bank-account/confirmation` | Verification `code` from the previous response | `204` · Empty body |
| `POST /wallet/bank-account/transactions` | New `requestId` UUID, `kind: "DEPOSIT"`, and `amount: "20.00"` | `200` · Ledger receipt for the simulated deposit |
| `POST /vouchers/simulated-purchases` | `{"amount":25,"kind":"TOP_UP"}` | `201` · Voucher ID, code, amount, and expiry |
| `POST /vouchers/redeem` | `{"code":"CrowPayDemo-TopUp-00000000000001"}` | `200` · Ledger posting ID and €10.00 credited |
| `GET /vouchers/merchant-balances` | — | `200` · List of merchant-specific balances |
| `GET /payments/p2p/recipient` | `?query=demo-sam` | `200` · Recipient ID and username |
| `GET /payments/p2p` | — | `200` · List of transfers |
| `POST /payments/p2p` | Recipient UUID, `amount: "5.00"`, and `Idempotency-Key` header | `200` · Transfer receipt with ledger posting ID |
| `GET /payments/merchant/shops` | — | `200` · List of available merchant IDs and names |
| `GET /payments/merchant/history` | — | `200` · List of merchant purchases or sales visible to the caller |
| `POST /payments/merchant` | Merchant UUID, `amount: "30.00"`, and `Idempotency-Key` header | `200` · Payment receipt with actual funding split |
| `POST /merchant-payment-requests` | Customer UUID, `amount: "30.00"`, and `description: "Monthly pass"` | `201` · New request ID |
| `GET /merchant-payment-requests/me` | — | `200` · List of the caller’s incoming requests |
| `GET /merchant-payment-requests/sent` | — | `200` · List of the merchant’s outgoing requests |
| `POST /merchant-payment-requests/{id}/confirm` | Request UUID in the path | `200` · Payment receipt with actual funding split |
| `POST /merchant-payment-requests/{id}/cancel` | Request UUID in the path, authenticated merchant owner or manager | `204` · Cancelled or already cancelled. `409` · Request already completed. |
| `POST /merchants` | `{"name":"Story Lantern"}` | `201` · Merchant record with `PENDING` status |
| `GET /merchants/me` | — | `200` · Caller’s merchant and membership role |
| `GET /merchants/me/overview` | — | `200` · Company balance, turnover, and currency |
| `GET /merchants/me/transactions` | `?kind=PAYOUT&page=0` | `200` · Paginated company payout records |
| `GET /merchants/me/payout-account` | — | `200` · Fictional account details and verification flag |
| `POST /merchants/me/payout-account/verification` | `{"accountHolder":"CrowPay Demo Merchant","iban":"DE00 0000 0000 0000 0000 00"}` | `201` · Test verification code |
| `POST /merchants/me/payout-account/confirmation` | `{"code":"<test-code>"}` | `200` · Fictional account with `verified: true` |
| `POST /merchants/me/payouts` | Payout request UUID and `amount: "10.00"` | `200` · Ledger posting ID, amount, and currency |
| `GET /admin/merchants/pending` | — | `200` · List of pending merchant applications |
| `POST /admin/merchants/{id}/approve` | Merchant UUID in the path | `200` · Merchant review result |
| `POST /admin/merchants/{id}/reject` | Merchant UUID in the path | `200` · Merchant review result |
| `GET /admin/manual-credits/recipient` | `?query=demo-alex` | `200` · Username and public recipient ID |
| `POST /admin/manual-credits` | Request UUID, recipient UUID, `amount: "5.00"`, and `reason: "Demo adjustment"` | `200` · Credit amount, reason, recipient, and ledger posting reference |
| `GET /admin/ledger-reconciliation` | `?offset=0&discrepanciesOnly=true` | `200` · Overall counts and the first page of discrepancies |
| `GET /admin/ledger-reconciliation/{kind}/{id}` | `PERSONAL`, a wallet UUID, and `?offset=0` | `200` · Saved balance, ledger total, and ledger entries |
| `GET /admin/overview/{section}` | `MERCHANTS` in the path | `200` · Merchant administration records |
| `PUT /admin/users/{id}/blocked` | Account UUID in the path and `{"blocked":true}` | `204` · Empty body |
| `PUT /admin/merchants/{id}/blocked` | Merchant UUID in the path and `{"blocked":true}` | `204` · Empty body |
| `GET /admin/payment-limits` | — | `200` · Configured payment limits |
| `PUT /admin/payment-limits/{kind}` | `P2P` in the path and `{"single":100,"daily":400,"monthly":1000}` | `204` · Empty body |
| `POST /admin/vouchers` | `{"amount":10,"quantity":1,"validDays":30}` | `201` · List with one issued voucher |
| `POST /admin/vouchers/{id}/block` | Voucher UUID in the path | `204` · Empty body |
