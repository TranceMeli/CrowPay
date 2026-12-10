# Understand CrowPay’s wallets, ledger, and security

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

## Balance types and roles

| Role | Main workflows |
| --- | --- |
| Customer | Manage account access, obtain and redeem simulated vouchers, send money, and pay merchants. |
| Merchant owner | Apply for merchant approval, request payments, view company activity, and verify a fictional account for simulated payouts. |
| Merchant manager | Request payments and view the approved company's wallet balance, turnover, and transaction history. |
| Administrator | Review merchant applications, manage account and merchant blocks, issue or block vouchers, set payment limits, and inspect ledger and audit records. |

| Balance | What adds to it | How funds leave it |
| --- | --- | --- |
| Personal wallet | A redeemed CrowPay voucher or an incoming personal transfer | Outgoing personal transfers and merchant payments |
| Customer's merchant credit | A redeemed voucher for that merchant | Payments to the same merchant |
| Company wallet | Completed customer payments to the merchant | Simulated payouts to the verified fictional business account |

During checkout, CrowPay uses matching merchant credit first and covers the remainder from the personal wallet. A voucher purchase creates a code. The balance changes on redemption.

## Architecture and ledger

- **React and TypeScript** provide the browser interface. React Router maps URLs to dashboard views. The merchant forms use Ant Design components and React Hook Form handles the merchant application. Vite serves the frontend and proxies API requests during development.
- **Spring Boot and Spring Security** handle request validation, account and role checks, and payment rules.
- **PostgreSQL** stores accounts, wallets, vouchers, requests, and ledger records. Flyway applies schema migrations at startup.
- **The ledger** records equal debit and credit entries for each posting. The balances and posting are updated in the same database transaction. Posted entries are append-only. A split merchant payment can produce two postings, one per funding source. A simulated payout debits the company wallet and credits a settlement account.

See the [Mermaid architecture diagrams](diagrams.md) for runtime components, the wallet and ledger class model, and the payment and payout sequences.

The API uses the signed-in account and merchant membership to scope requests. Company history combines completed merchant payments and payouts. Its amount and posting references come from stored records. Retrying a payout with the same request ID and amount returns the original receipt.

The review estimates funding using the last loaded balances. The backend checks available funds and payment limits when it books the payment. Creating a request leaves both wallets unchanged until the named customer confirms it.

## Security and privacy

- Passwords are hashed with Argon2id. Failed logins are rate-limited.
- The frontend keeps the access token in memory. The refresh token stays in a `Secure`, `HttpOnly`, `SameSite=Strict` cookie scoped to `/api/v1/auth`.
- Login, refresh, and sign-out require CSRF protection. Refresh tokens rotate, and replay revokes the affected session.
- The backend checks roles, merchant membership, and account blocks when authorizing protected operations.
- Keep database credentials out of version control. The local demo uses published test credentials and is intended for loopback access with simulated data.

### Privacy

Open **Privacy and cookies** from the app footer, registration, or checkout. Use **Account → Privacy → Download profile (JSON)** to download the five profile fields shown in Account. The download covers the visible profile and omits payment records and internal logs. CrowPay uses cookies for authentication and request protection. This build has no analytics or marketing trackers, so it presents no consent prompt for those categories.

Before any public deployment, document the actual controller and contact channel, legal bases, recipients and processors, any international transfers, and retention periods. Define how to handle data rights requests, including access beyond the profile download, corrections, restrictions, and erasure. Plan how to handle identities in payment and ledger records before adding an account deletion feature. Assess processor agreements, hosting and storage security, administrator MFA, incident response, and whether a DPIA is needed.
