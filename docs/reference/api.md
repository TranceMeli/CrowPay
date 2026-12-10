# API reference

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-10 -->

The [OpenAPI contract](../openapi.yaml) is the authoritative list of all operations, parameters, security requirements, and response schemas. Responses below use sample data. Replace UUIDs and tokens with values from your local instance.

## Common endpoints

| Method | Path | Access |
| --- | --- | --- |
| `POST` | `/api/v1/auth/register` | Public |
| `POST` | `/api/v1/auth/login` | Public with a CSRF cookie and matching header |
| `GET` | `/api/v1/wallet` | Signed-in customer |
| `GET` | `/api/v1/wallet/activity` | Signed-in customer |
| `POST` | `/api/v1/vouchers/redeem` | Signed-in customer |
| `POST` | `/api/v1/vouchers/simulated-purchases` | Signed-in customer with a personal wallet |
| `GET` | `/api/v1/payments/p2p/recipient` | Signed-in customer |
| `POST` | `/api/v1/merchant-payment-requests/{id}/confirm` | Customer named on the request |
| `POST` | `/api/v1/merchant-payment-requests/{id}/cancel` | Owner or manager of the approved, active merchant that sent the request |
| `GET` | `/api/v1/merchants/me/overview` | Owner or manager of an approved, active merchant |
| `GET` | `/api/v1/merchants/me/transactions` | Owner or manager of an approved, active merchant |
| `POST` | `/api/v1/merchants/me/payouts` | Owner of an approved, active merchant with a verified demo account |
| `GET` | `/api/v1/admin/merchants/pending` | Platform administrator |

With a valid CrowPay access token in the PowerShell variable `$accessToken`, read the signed-in customer's wallet.

```powershell
Invoke-RestMethod http://localhost:8082/api/v1/wallet -Headers @{
    Authorization = "Bearer $accessToken"
}
```

On a fresh demo, the expected response for Alex is HTTP `200` with `{"currency":"EUR","balance":"75.00"}`. Use the demo frontend port when calling the demo's API through Vite. See [Configuration](configuration.md).

## Request and response examples

For all operations, see the [request and outcome examples](api-examples.md).

| Request | Example input | Successful response |
| --- | --- | --- |
| `GET /api/v1/auth/csrf` | No body | `200`, a CSRF cookie and JSON with `headerName` and `token` |
| `POST /api/v1/auth/login` | Username and password, plus the CSRF cookie and matching header | `200`, bearer access token and HttpOnly refresh cookie |
| `POST /api/v1/vouchers/simulated-purchases` | `{"amount":25,"kind":"TOP_UP"}` | `201`, voucher code, amount, and expiry. Wallet balance stays unchanged. |
| `POST /api/v1/vouchers/redeem` | `{"code":"CrowPayDemo-TopUp-00000000000001"}` | `200`, a €10.00 credit with a `postingId` and `merchantName: null` for the personal wallet |
| `POST /api/v1/merchant-payment-requests/{id}/confirm` | Request ID in the path. No body. | `200`, a `paymentId` and the actual `merchantCredit` and `walletAmount` |
| `POST /api/v1/merchant-payment-requests/{id}/cancel` | Request ID in the path. No body. | `204` with an empty body, including a retry of a successful cancellation |
| `GET /api/v1/merchants/me/transactions?kind=PAYOUT&page=0` | Payout-only filter and first page | `200`, `entries`, `page`, and `hasMore` |
| `POST /api/v1/merchants/me/payouts` | `{"requestId":"8c3d38ce-2a14-460d-a8f5-85466ee23d17","amount":"10.00"}` | `200`, `postingId`, `amount: "10.00"`, and `currency: "EUR"` |

Use the same payout request ID and amount to retrieve the original receipt after an ambiguous response.

## Error responses

| Status | Typical cause |
| --- | --- |
| `400` | Invalid fields, unsupported amount, or an inverted date range |
| `401` | Missing, invalid, or expired credentials |
| `403` | Missing authorization or CSRF proof where required |
| `404` | The requested resource is unavailable to the caller |
| `409` | State conflict, such as a used voucher or insufficient funds |
| `422` | A payment limit was exceeded |
| `429` | Too many login attempts. Read the `Retry-After` header. |

Payment request confirmation returns HTTP `409` with code `REQUEST_CANCELLED` when the merchant has cancelled the request. Cancellation returns HTTP `409` with code `REQUEST_COMPLETED` after payment has committed.

See each operation in the [OpenAPI contract](../openapi.yaml) for its applicable statuses and declared error payloads. See [local troubleshooting](../how-to/run-locally.md#troubleshooting) for connection errors.
