# CrowPay

[![Java 21](https://img.shields.io/badge/Java-21-007396?style=for-the-badge&logo=openjdk&logoColor=white)](backend/backend/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-1F6F43?style=for-the-badge&logo=springboot&logoColor=white)](backend/backend/pom.xml)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-41668F?style=for-the-badge&logo=postgresql&logoColor=white)](backend/backend/src/main/resources/application.properties)
[![Flyway](https://img.shields.io/badge/Flyway-B32629?style=for-the-badge&logo=flyway&logoColor=white)](backend/backend/src/main/resources/db/migration)

[![React](https://img.shields.io/badge/React-20232A?style=for-the-badge&logo=react&logoColor=61DAFB)](frontend/package.json)
[![TypeScript](https://img.shields.io/badge/TypeScript-3178C6?style=for-the-badge&logo=typescript&logoColor=white)](frontend/package.json)
[![Vite](https://img.shields.io/badge/Vite-6248C7?style=for-the-badge&logo=vite&logoColor=white)](frontend/vite.config.ts)
[![Playwright](https://img.shields.io/badge/Playwright-236846?style=for-the-badge)](frontend/playwright.config.ts)

CrowPay is a full-stack payment simulator built with Spring Boot, PostgreSQL and React. Customers can send money and pay merchants, merchants can request payments and simulate payouts, and administrators can trace transactions in a double-entry ledger. All funds and bank operations are simulated.

[Project overview](README.md) · [CrowPay documentation](docs/crowpay.md) · [Demo quickstart and test accounts](docs/demo-quickstart.md) · [MIT License](LICENSE)

## Preview

The **Everyday Payments** wallet keeps **Send**, **Requests**, **Add money** and **Withdraw** next to the personal balance. Merchant credit appears separately because it can only be spent with the issuing merchant.

![CrowPay Everyday Payments dashboard with wallet actions, recent activity and merchant credit](docs/screenshots/crowpay-preview.png)

<details>
<summary>Compare tablet and mobile layouts</summary>

At 800 px and below, **Wallet**, **Send**, **Activity** and **Requests** move to a fixed bottom bar. Account and role-specific tools stay in the header.

<p>
  <img src="docs/screenshots/everyday-tablet.png" width="48%" alt="Tablet wallet at 768 pixels with bottom navigation">
  <img src="docs/screenshots/everyday-mobile.png" width="30%" alt="Mobile wallet at 390 pixels with actions below the balance">
</p>

</details>

## Quickstart

1. Install the project JDK, Node.js, and PostgreSQL on Windows. Set up the database and start the application using the [demo quickstart](docs/demo-quickstart.md).
2. Sign in as `demo-alex` using the demo password. In a fresh demo, Wallet shows €75 in the personal wallet, €25 in Loop Meadow credit, and a €30 payment request.
3. Open **Requests** to review the €30 Loop Meadow payment. With the starting balances, €25 comes from merchant credit and €5 from the personal wallet. Follow the [first payment and payout tutorial](docs/tutorials/first-payment-and-payout.md) to confirm the request and view the payout receipt.

## Features

- **Customers** can hide balances, redeem vouchers, pay at checkout and [simulate deposits and withdrawals](docs/crowpay.md#mvp-customer-banking). **Send again** selects a recent recipient and leaves the amount blank.
- **Merchants** can apply for approval, verify a fictional bank account, track payment requests and review company payments and payouts.
- **Administrators** can review applications, block accounts or merchants, manage vouchers and inspect ledger entries and audit records.

## Documentation

- [Tutorial](docs/tutorials/first-payment-and-payout.md)
- [How-to guides](docs/crowpay.md#common-tasks)
- [API reference](docs/reference/api.md) and [configuration reference](docs/reference/configuration.md)
- [Architecture and design explanation](docs/explanation/architecture.md)
- [Test results](test.md) and [responsive layout checks](test.md#everyday-payments)
- [Contributing](CONTRIBUTING.md) and [changelog](CHANGELOG.md)

## Run the backend locally

The backend uses Spring Boot 4.2.0 and targets Java 21. On Windows, start PostgreSQL and make sure the development database `payflow` exists on port 5432. The current local configuration connects as `postgres` and reads its password from the `DB_PASSWORD` environment variable.

In IntelliJ IDEA, open the backend Maven project, set `DB_PASSWORD` in the run configuration, and run [BackendApplication](backend/backend/src/main/java/com/example/backend/BackendApplication.java). Alternatively, with a JDK and the environment variable available in PowerShell, run these commands from the project root.

```powershell
Set-Location backend/backend
.\mvnw.cmd spring-boot:run
```

In a second PowerShell window, check the running service.

```powershell
Invoke-RestMethod http://localhost:8082/actuator/health
```

The expected status is `UP`. The backend uses port **8082**. PostgreSQL uses **5432**.

## How the project took shape

### 1. Connect Spring Boot to PostgreSQL

We began with the existing Maven backend and React frontend. Before writing registration code, we started the backend against the local database and checked the connection in the startup log. This gave us a way to distinguish a database configuration problem from a bug in a feature.

We added the Spring Boot Flyway starter so that starting the application also runs pending SQL migrations. Flyway keeps a record in `flyway_schema_history`. Hibernate is configured with `ddl-auto=validate`, so startup also checks whether the tables match the Java entity mappings. [Backend configuration](backend/backend/src/main/resources/application.properties)

### 2. Give each user a durable identity

The first migration created `app_user`. Each account has an internal UUID for database references and a separate public CrowPay ID that can be shared with another user. A new account starts with the `USER` role. Timestamps record when it was created, verified, or blocked.

Unique indexes on `lower(username)` and `lower(email)` make capitalization irrelevant to uniqueness. This rule belongs in PostgreSQL because two registrations can arrive at the same time. We applied the migration twice against the same test database. Flyway created the table on the first startup and recognized the recorded version on the second. [First SQL migration](backend/backend/src/main/resources/db/migration/V1__create_users.sql)

### 3. Read and write accounts from Java

The `AppUser` entity maps a Java object to a row in `app_user`. The repository gives application code methods to store that object and find it by username, email, or public ID. PostgreSQL supplies the public ID and creation time when the row is inserted.

The repository test saves a user and clears Hibernate’s in-memory persistence context before looking it up. That extra step checks that Java can read the stored row back from PostgreSQL. [Entity](backend/backend/src/main/java/com/example/backend/user/entity/AppUser.java) · [Repository test](backend/backend/src/test/java/com/example/backend/user/AppUserRepositoryTests.java)

### 4. Accept a registration over HTTP

The first complete request travels from the controller through the registration service to the repository. The controller checks the request fields. The service hashes the password with Argon2id and creates a user with the default role. Once PostgreSQL accepts the insert, the controller returns the public ID.

| Request outcome | HTTP response |
| --- | --- |
| Account created | `201 Created` with a `payflowId` |
| Invalid field or malformed JSON | `400 Bad Request` with `INVALID_REGISTRATION` |
| Username or email already taken | `409 Conflict` with `IDENTITY_ALREADY_USED` |

During testing, the database correctly rejected a duplicate, but the client received HTTP 401. The service now identifies a uniqueness violation by PostgreSQL’s structured error code and constraint name. This keeps the API response consistent across database language settings. The HTTP tests also verify the stored password hash and confirm that a caller who supplies an admin role still receives a regular user account. [Registration service](backend/backend/src/main/java/com/example/backend/auth/service/RegistrationService.java) · [HTTP tests](backend/backend/src/test/java/com/example/backend/auth/RegistrationHttpTests.java)

### 5. Sign in and authenticate a request

The login endpoint accepts a username and password. It looks up the username case-insensitively and uses the same Argon2id encoder as registration to verify the password. An unknown username, a wrong password, and a blocked account all receive HTTP 401 with the same error code, `INVALID_CREDENTIALS`. Invalid request fields receive HTTP 400.

A successful login returns an RSA-signed JWT access token with the user's public CrowPay ID as its subject. The client sends the token in an Authorization header for protected requests. Spring Security checks the signature, issuer, and time claims. A database check also enforces account blocks on the next request, even for a token issued before the block. The local backend generates its signing key in memory at startup, so restarting it invalidates issued tokens. [Login service](backend/backend/src/main/java/com/example/backend/auth/service/LoginService.java) · [Token configuration](backend/backend/src/main/java/com/example/backend/config/AccessTokenConfig.java)

### 6. Renew access and sign out

Login sends a random refresh token exclusively in a host-only `HttpOnly; Secure; SameSite=Strict` cookie scoped to `/api/v1/auth`. The browser manages this cookie. The frontend keeps the access token in memory and never writes refresh tokens to localStorage or sessionStorage. Each login creates a separate session with a fixed seven-day expiry.

| Endpoint under `/api/v1/auth` | Behavior |
| --- | --- |
| `GET /csrf` | Sets a CSRF cookie and returns the header name and masked token for subsequent POST requests. |
| `POST /refresh` | Exchanges the current cookie for a new cookie and a ten-minute access token. An expired, blocked, revoked, missing, or reused refresh token receives HTTP 401. |
| `POST /logout` | Revokes the current refresh session, expires its cookie, and returns HTTP 204. An issued access token can remain valid until expiry. The frontend should discard its in-memory access token on logout. |

PostgreSQL stores a SHA-256 digest for each refresh token. Rotation locks the session row so two requests cannot both exchange the same token successfully. Presenting an older generation revokes that entire session, including its newest refresh token. Browser clients should coordinate refresh requests across tabs. Other signed-in sessions remain independent. [Session migration](backend/backend/src/main/resources/db/migration/V2__create_refresh_sessions.sql) · [Rotation and revocation](backend/backend/src/main/java/com/example/backend/auth/service/RefreshSessions.java)

For browser calls from `http://localhost:5178`, send `credentials: "include"` on the CSRF request, login, refresh, and logout. On each of those three POST requests, echo the CSRF response token in the header named by `headerName`. Missing or incorrect CSRF proof receives HTTP 403. Use HTTPS for hosted environments. For an HTTP-only local client that cannot send Secure cookies on localhost, set `PAYFLOW_AUTH_SECURECOOKIE=false` for that local backend run.

### 7. Read the signed-in user's profile

`GET /api/v1/users/me` uses the public CrowPay ID in the validated bearer token to look up the account. The frontend receives `username`, `email`, `payflowId`, `role`, and `emailVerified`. Reading the account on each request lets a change in verification status appear while the same access token is still valid. The response carries `Cache-Control: no-store` because it contains personal information. A missing or invalid token, or an account block, produces HTTP 401. The existing user table contains all five values. [Profile controller](backend/backend/src/main/java/com/example/backend/user/controller/ProfileController.java)

### 8. Change a password and sign out existing sessions

`POST /api/v1/auth/password` accepts a bearer access token and a JSON object with `currentPassword` and `newPassword`. The client can use the CSRF cookie and header from the login flow. The replacement must differ from the current password and contain 15 to 128 characters. An incorrect current password returns HTTP 401. Invalid replacement input returns HTTP 400.

On success, the endpoint returns HTTP 204 and expires the refresh cookie. In one database transaction it updates the Argon2id hash, increments the account's credential version, and revokes all refresh sessions for that account. Each access token carries the version at issuance. Once the transaction commits, old tokens fail validation, including tokens issued earlier in the same second. The client should discard its access token and sign in with the new password. [Password change service](backend/backend/src/main/java/com/example/backend/auth/service/PasswordChangeService.java) · [Credential version migration](backend/backend/src/main/resources/db/migration/V3__add_credential_version.sql)

### 9. Verify an email address in the local simulation

Enable the `local-mail` Spring profile in the backend run configuration (`SPRING_PROFILES_ACTIVE=local-mail`) and start the backend. The test profile also enables the simulation. The signed-in user can request a simulated email addressed to the address currently on their account. The request returns its recipient and code directly to the local client. This exercises the verification workflow without delivering mail or proving control of a real inbox. These simulation endpoints are disabled in the default configuration.

| Authenticated POST endpoint | Result |
| --- | --- |
| `/api/v1/auth/email-verification/request` | Returns a simulated message with HTTP 200. Its random code expires after 15 minutes. A new request replaces the previous code. An already verified account receives 409. |
| `/api/v1/auth/email-verification/confirm` | Accepts JSON with a `code` field. A valid code returns 204 and sets `emailVerified` to true. A wrong, expired, replaced, or consumed code returns 400. |

PostgreSQL stores the code's digest and expiry on the account row. A single conditional update checks the account, code, and expiry, marks the address verified, and clears the challenge. This makes successful consumption atomic. [Verification service](backend/backend/src/main/java/com/example/backend/auth/service/EmailVerificationService.java) · [Migration](backend/backend/src/main/resources/db/migration/V4__add_email_verification_challenge.sql)

### 10. Recover a password through the simulated mailbox

The `local-mail` and `test` profiles expose two anonymous JSON endpoints. Fetch `GET /api/v1/auth/csrf` first and include its cookie and header in both POST requests, as in the login example. Recovery is available for verified, active accounts.

1. Send `{"email":"demo@example.test"}` to `POST /api/v1/auth/password-reset/request`. A syntactically valid request returns an empty HTTP 202 response for eligible, unknown, unverified, and blocked addresses.
2. In the local simulation, the recipient reads the code from `~/.payflow/local-mail/<payflowId>.txt`. The ID is available from the registration response. The mailbox is a directory on the backend computer, accessible to the local operator. Keep it private. Set `payflow.mail-directory` to choose another directory.
3. Send `{"code":"<mailbox code>","newPassword":"<15 to 128 characters>"}` to `POST /api/v1/auth/password-reset/confirm`. A new request replaces the previous code. A code expires after 15 minutes. A successful reset returns 204, consumes the code, and revokes existing access and refresh tokens. Invalid input or an unusable code returns 400.

PostgreSQL stores the digest. The local mailbox contains the simulated delivery and has no HTTP read endpoint. Code consumption, password replacement, and session revocation share one database transaction. An authenticated password change also clears any pending recovery code. [Recovery service](backend/backend/src/main/java/com/example/backend/auth/service/PasswordRecoveryService.java)

### 11. Limit failed logins and record security events

`POST /api/v1/auth/login` counts failed credential checks over a rolling 15-minute window. The fifth failure for the same case-insensitive username and client IP starts a 15-minute cooldown for that pair. The thirtieth failure from one IP starts a 15-minute cooldown for every username at that address. The threshold failure returns the usual 401. Subsequent requests during a cooldown receive HTTP 429 with `LOGIN_THROTTLED` and a `Retry-After` header in seconds. Throttled requests do not extend the cooldown. Successful logins do not erase earlier failures.

PostgreSQL serializes decisions for each client address, so concurrent requests and multiple backend processes share the same limits. The local setup uses the remote address from the servlet connection. The `login_event` table records the time and outcome of each admitted, failed, or throttled login attempt. SHA-256 digests identify the address and normalized username for correlation. Passwords, tokens, cookies, and request bodies are excluded. [Login limits](backend/backend/src/main/java/com/example/backend/auth/service/LoginAttempts.java) · [Audit table](backend/backend/src/main/resources/db/migration/V6__record_login_events.sql)

### 12. Register a merchant company

An authenticated user can apply with `POST /api/v1/merchants` and a JSON body such as `{"name":"River Street Books"}`. The backend creates a company in `PENDING` status and assigns the caller the merchant role `OWNER`. It returns HTTP 201 with `id`, `name`, `status`, and the caller's membership `role`. A blank name or a name longer than 120 characters returns 400.

Company creation and owner membership share one PostgreSQL transaction. A user can have one merchant membership, while a company can have multiple members. If two applications from one user arrive together, the losing request returns 409 and its company insert rolls back. The global user role stays independent of the merchant membership.

`GET /api/v1/merchants/me` uses the caller's bearer token to return their company and their own role. All three merchant roles (`OWNER`, `MANAGER`, `EMPLOYEE`) can read this view. A user without a membership receives 404. Registration always assigns the initial owner; assigning additional members, reviewing applications, and creating the company wallet are later workflows. [Merchant service](backend/backend/src/main/java/com/example/backend/merchant/service/MerchantService.java) · [Merchant schema](backend/backend/src/main/resources/db/migration/V7__create_merchants.sql)

### 13. Review pending merchant applications

A signed-in global administrator can review merchant applications. CrowPay checks the current database role on each request. An owner's merchant membership alone grants no review permission. Use an account with the global `ADMIN` role and send its bearer token.

| Endpoint | Successful response |
| --- | --- |
| `GET /api/v1/admin/merchants/pending` | HTTP 200 with an array of pending applications, oldest first. Each contains the merchant ID, company name, and application timestamp. |
| `POST /api/v1/admin/merchants/{id}/approve` | HTTP 200 with the merchant ID, status `APPROVED`, and review timestamp. |
| `POST /api/v1/admin/merchants/{id}/reject` | HTTP 200 with the merchant ID, status `REJECTED`, and review timestamp. |

Both POST requests take an empty body. A decision changes a pending merchant's status and records the reviewer, outcome, and time in one transaction. When two administrators decide the same application concurrently, one decision commits and the other receives HTTP 409. An unknown merchant returns 404 to an administrator. Members can see the final status through `GET /api/v1/merchants/me`. Wallet creation belongs to the wallet and ledger milestone. [Review service](backend/backend/src/main/java/com/example/backend/administration/service/MerchantReviewService.java) · [Review record migration](backend/backend/src/main/resources/db/migration/V8__record_merchant_reviews.sql)

### 14. Sign in through the React frontend

Start the backend on port 8082. In a second PowerShell window, run the following from the project root. On a fresh checkout, run `npm.cmd ci` in the frontend directory before starting Vite.

```powershell
Set-Location frontend
npm.cmd run dev
```

Open [the local CrowPay app](http://localhost:5178) and enter a registered username and password. Vite forwards API calls to the local backend. The form requests CSRF protection before sign-in, then uses the access token to fetch the profile. Reloading the page restores the session through the HttpOnly refresh cookie. Sign out revokes the refresh session and returns to the form. The demo credentials for this development database are supplied separately.

## Try registration, login, and profile lookup

This PowerShell example creates one account in the running development database. Running it again with the same details exercises the conflict response.

```powershell
$registration = @{
    username = 'DemoUser'
    email = 'demo@example.test'
    password = 'Example for local testing only'
} | ConvertTo-Json

Invoke-RestMethod -Method Post -Uri 'http://localhost:8082/api/v1/auth/register' -ContentType 'application/json' -Body $registration
```

Sign in with the account just created. The response includes `accessToken`, `tokenType` (`Bearer`), and `expiresIn` (600 seconds). This example keeps the token in memory and uses it to read the account profile.

```powershell
$credentials = @{ username = 'DemoUser'; password = 'Example for local testing only' } | ConvertTo-Json
$csrf = Invoke-RestMethod 'http://localhost:8082/api/v1/auth/csrf' -SessionVariable browserSession
$headers = @{}
$headers[$csrf.headerName] = $csrf.token
$login = Invoke-RestMethod -Method Post -Uri 'http://localhost:8082/api/v1/auth/login' -WebSession $browserSession -Headers $headers -ContentType 'application/json' -Body $credentials
Invoke-RestMethod 'http://localhost:8082/api/v1/users/me' -Headers @{ Authorization = "Bearer $($login.accessToken)" }
```

## Try simulated email verification

To try the email flow after the login example, run the following in the same PowerShell window with the backend's `local-mail` profile active.

```powershell
$auth = @{ Authorization = "Bearer $($login.accessToken)" }
$verificationUrl = 'http://localhost:8082/api/v1/auth/email-verification'
$mail = Invoke-RestMethod -Method Post -Uri "$verificationUrl/request" -Headers $auth
$confirmation = @{ code = $mail.code } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri "$verificationUrl/confirm" -Headers $auth -ContentType 'application/json' -Body $confirmation
Invoke-RestMethod 'http://localhost:8082/api/v1/users/me' -Headers $auth
```

## Run the backend tests

For individual test cases, screenshots of the recorded results, and instructions for reproducing them, see the [backend test report](test.md).

Create a separate local database named `payflow_test` and make it accessible to the configured PostgreSQL user. The test profile selects this database by default. To use another dedicated test database, set `PAYFLOW_TEST_DB_URL` to its JDBC URL. From `backend/backend`, with `DB_PASSWORD` available, run:

```powershell
.\mvnw.cmd test
```

At the merchant review milestone, all eighteen tests passed against a temporary PostgreSQL database. The merchant HTTP suite verified approval and rejection, permission changes, audit records, and conflicting decisions. [Test profile](backend/backend/src/test/resources/application-test.properties)

### 15. Create personal and merchant wallets

Flyway creates a zero-balance EUR wallet for each existing `USER` and approved merchant, including existing demo accounts. The global `USER` role identifies eligible personal accounts at migration time. Every subsequent private registration creates the account and wallet in one transaction. Merchant approval creates the company wallet in the same transaction as the decision and review record.

The database requires exactly one owner per wallet and allows each user or merchant to own at most one wallet. A merchant wallet belongs to the company and is independent of the personal wallets held by its members. PostgreSQL stores balances as `numeric(19,2)`. [Wallet migration](backend/backend/src/main/resources/db/migration/V9__create_wallets.sql)

All 18 backend tests passed against a fresh PostgreSQL test database. The HTTP tests checked the EUR opening balance after registration and approval and the absence of a company wallet while pending or after rejection. A separate upgrade check applied V9 to a populated V8 schema and verified that it created wallets only for the existing USER and approved merchant.

### 16. Show the personal wallet balance

`GET /api/v1/wallet` uses the caller's bearer token to find their personal wallet. It returns `currency` and `balance`, with the balance represented as a decimal string to preserve precision. An account without a personal wallet receives HTTP 404. React loads the balance alongside the profile after sign-in and session restoration. If the wallet request fails, the profile remains usable and shows that the balance is unavailable.

All 19 backend tests passed. The new HTTP test checked two distinct balances and rejected a request without a token. The frontend build and lint checks passed, and the existing demo account returned `0.00 EUR` through the local Vite proxy.

### 17. Establish the double-entry ledger

Flyway creates a ledger account for every existing wallet and a system account named `SIMULATED_FUNDING` for future simulated top-ups. PostgreSQL creates the corresponding account whenever a new wallet is inserted, within the same transaction.

Each initial journal transaction has two entries on distinct accounts, one debit and one credit for the same positive EUR amount. PostgreSQL checks this rule at commit, after both entries can be inserted. The database rejects changes to posted transactions and entries. [Ledger migration](backend/backend/src/main/resources/db/migration/V10__create_ledger.sql)

All 19 backend tests passed on a fresh PostgreSQL test database. Direct SQL checks confirmed automatic account creation, acceptance of a balanced transaction, rejection of unequal amounts, and protection against editing or deleting journal history.

### 18. Post journal entries and update wallet balances

The internal posting service supports simulated funding and wallet-to-wallet transfers. Each operation writes an equal debit and credit and updates the affected wallet balances in the same PostgreSQL transaction. Wallets are locked in ID order so concurrent transfers acquire locks consistently. Transfers require sufficient funds and amounts must be positive and expressible in whole cents.

The calling feature supplies a unique posting UUID. Repeating the same posting ID, accounts, and amount returns the existing transaction. Reusing the ID with different details is rejected. [Posting service](backend/backend/src/main/java/com/example/backend/ledger/LedgerPostingService.java)

All 21 backend tests passed on PostgreSQL. The posting tests checked balanced entries, exact wallet balances, retries, conflicting IDs, and rollback when the source wallet has insufficient funds.

### 19. Issue and redeem simulated vouchers

Administrators issue vouchers for 10, 25, 50, or 100 EUR. Each issue request accepts a quantity from 1 to 50 and a validity period from 1 to 365 days. The response includes the randomly generated codes. PostgreSQL retains only their digests, so copy the codes from the issuance response.

| Endpoint | Request and result |
| --- | --- |
| `POST /api/v1/admin/vouchers` | With an administrator bearer token, send `{"amount":25,"quantity":1,"validDays":30}`. HTTP 201 returns the voucher ID, code, amount, and expiry for each voucher. |
| `POST /api/v1/admin/vouchers/{id}/block` | With an administrator bearer token, block an active voucher. Success returns HTTP 204. |
| `POST /api/v1/vouchers/redeem` | With a user bearer token, send `{"code":"<issued code>"}`. HTTP 200 returns the ledger posting ID, amount, and currency. Expired, blocked, already redeemed, and unknown codes receive HTTP 409. |

Redemption locks the voucher row and calls the ledger using the voucher ID as its posting ID. The wallet credit, ledger entries, and redemption record commit together. The updated balance can be read through `GET /api/v1/wallet`. [Voucher service](backend/backend/src/main/java/com/example/backend/voucher/VoucherService.java)

All 23 backend tests passed on PostgreSQL. The voucher integration tests verified issuance permissions, a 25 EUR wallet credit, both ledger entries, and rejection of reused, blocked, and expired codes.

### 20. Redeem demo vouchers from the profile

The signed-in profile accepts a CrowPay voucher code. After redemption, it fetches the wallet balance again so the displayed balance reflects the committed ledger posting. The form confirms the amount credited and shows an error when the voucher is unavailable.

The local development database has four single-use demo vouchers labeled Pixel Harbor, Loop Meadow, Story Lantern, and Frame Orchard. The fictional labels identify the demo samples. Codes are supplied separately and expire 30 days after issuance. A separate local API check credited 10 EUR and confirmed that a second redemption returned HTTP 409.

### 21. Keep merchant voucher balances separate

Voucher issuance accepts an optional `kind` field. Existing vouchers and requests without that field use `TOP_UP` and credit the general CrowPay balance. Use `"kind":"MERCHANT"` together with the `merchantId` of an approved merchant to issue restricted credit. Each redemption writes the balance update and both ledger entries in the same transaction. The database keeps one restricted balance per user and merchant.

The profile displays the general balance and each merchant balance separately. The authenticated endpoint `GET /api/v1/vouchers/merchant-balances` lists the caller's merchant balances. The local demo includes a general top-up and a Loop Meadow voucher. Merchant checkout will enforce the spending restriction when that flow is introduced. [Migration](backend/backend/src/main/resources/db/migration/V12__add_merchant_vouchers.sql)

All 24 backend tests passed on PostgreSQL. The new test checked the separate balances, customer isolation, repeated credits for the same merchant, ledger entries, and rejection of a reused code. The frontend build and lint checks passed, and both balance endpoints responded through the local Vite proxy.

### 22. Adopt the CrowPay working name

The web app uses a text-only CrowPay wordmark with the existing green palette. The account heading reads “Your CrowPay account” and the general balance is labeled “Personal wallet”. The API continues to expose the public account ID as `payflowId`.

The React production build and ESLint verified the updated interface.

### 23. Apply the forest green and mint palette

The login and profile share CSS color variables for brand green, primary actions, mint highlights, surfaces, and text. The personal wallet uses the mint highlight with dark text. The frontend production build and ESLint passed.

### 24. Transfer personal wallet funds between users

Send `POST /api/v1/payments/p2p` with a bearer token, a client-generated UUID in the `Idempotency-Key` header, and JSON such as `{"recipientId":"<CrowPay ID>","amount":5.00}`. The server identifies the sender from the token. A successful response contains the posting ID, recipient ID, decimal amount, currency, and booking time. Reuse the same key when retrying the same instruction. Reusing the key with a different recipient or amount returns HTTP 409.

The transfer uses personal EUR wallets and checks for active accounts. A missing or blocked recipient returns 404, a self-transfer returns 400, an exceeded limit returns 422, and insufficient funds returns 409. Default limits are 500 EUR per transfer, 1,000 EUR over the preceding 24 hours, and 5,000 EUR over the preceding 30 days. Configure them with `crowpay.p2p.single-limit`, `crowpay.p2p.daily-limit`, and `crowpay.p2p.monthly-limit`.

PostgreSQL serializes transfer requests by sender so retries and limit checks see earlier committed transfers. The payment record, journal, and both wallet snapshots commit in one transaction. [Transfer service](backend/backend/src/main/java/com/example/backend/payment/PeerTransferService.java)

All 27 backend tests passed on PostgreSQL. The transfer integration tests checked exact balances after a 5 EUR transfer, duplicate request IDs, individual and rolling limits, blocked recipients, and insufficient funds. A separate concurrent HTTP check returned the same success outcome for a transfer and its retry, rejected the competing transfer, and verified that only 5 EUR moved.

### 25. Review and send transfers from the profile

The profile displays each merchant balance on a separate light-green card. The transfer form accepts a recipient's CrowPay ID and a EUR amount, then shows both for confirmation. After success, the app reloads the personal wallet balance. A retry from the same confirmation screen uses the same request ID so an uncertain response cannot produce a duplicate booking.

The production build and ESLint passed. A local browser check verified the Loop Meadow card color and opened and canceled a transfer review with a comma decimal amount.

### 26. Show incoming and outgoing transfers

The profile displays the latest 25 peer transfers, newest first. Each row shows the counterparty's username, booking time in the browser's local time zone, and the EUR amount with a direction sign. The authenticated `GET /api/v1/payments/p2p` endpoint reads only transfers involving the caller. After sending money, the profile reloads the history alongside the personal wallet balance.

All 27 PostgreSQL backend tests passed. The transfer test verified opposite directions for the two participants and an empty history for an uninvolved account. The frontend build and ESLint passed. A signed-in request through the local Vite proxy returned HTTP 200 with a no-store cache directive.

### 27. Pay an approved merchant

The profile lists approved merchants with company wallets under **Pay a merchant**. Review the merchant and amount before confirming. Checkout uses the customer's credit for that merchant first, then the personal wallet for the remainder. The receipt shows both amounts, and the profile reloads both balance types.

The authenticated `GET /api/v1/payments/merchant/shops` route lists eligible merchants. Send `POST /api/v1/payments/merchant` with a bearer token, a UUID in the `Idempotency-Key` header, and the merchant ID and EUR amount in the JSON body. When two sources fund a purchase, two balanced ledger postings and the payment record commit together. Retrying the same request returns the saved receipt. [Checkout service](backend/backend/src/main/java/com/example/backend/payment/MerchantPaymentService.java)

All 28 PostgreSQL backend tests passed. The checkout test verified that another shop cannot use Loop Meadow credit and that a 30 EUR payment consumes 25 EUR of matching credit and 5 EUR from the personal wallet exactly once. The frontend build and ESLint passed. Loop Meadow appeared in the authenticated catalog through the local Vite proxy.

### 28. Request a payment from a specific customer

Owners and managers of approved merchants can send a payment request from **Payment requests** using the customer's CrowPay ID, a EUR amount, and a description. The recipient sees the request in the same section after signing in or reloading. The review shows the merchant, amount, and description before confirmation.

The authenticated `POST /api/v1/merchant-payment-requests` endpoint accepts `customerId`, `amount`, and `description`. The customer reads their latest 25 requests through `GET /api/v1/merchant-payment-requests/me` and confirms one through `POST /api/v1/merchant-payment-requests/{id}/confirm`. The server uses the saved merchant and amount. Confirmation locks the request, saves its payment receipt in the same transaction, and returns that receipt on retries. Checkout applies matching merchant credit before the personal wallet.

All 29 PostgreSQL backend tests passed. The new integration test verified merchant permissions, customer isolation, paid status, and a single 5 EUR credit after two confirmations. The frontend build and ESLint passed, and the authenticated inbox returned HTTP 200 through the local Vite proxy.

### 29. Track sent payment requests

The merchant profile lists the latest 25 requests for the member's company under **Sent payment requests**. Each row shows the customer, description, amount, sending time, and payment status. Paid requests also show the payment time. The list reloads after a new request is sent. **Refresh sent requests** picks up payments made by customers while the profile is open.

The authenticated `GET /api/v1/merchant-payment-requests/sent` endpoint checks the caller's current owner or manager membership in an approved merchant. It reads only requests belonging to that company and derives the paid status from the linked payment.

All 29 PostgreSQL backend tests passed. The payment request test verified the pending and paid states, denied access without membership, and isolated requests from another merchant. The frontend build and ESLint passed. A local HTTP check confirmed that the regular demo account receives HTTP 403.

### 30. Show completed merchant payments

The profile displays recent purchases and, for merchant owners and managers, their company's sales under **Merchant payment history**. Each entry shows its counterparty, amount, and booking time. Payment requests also show their original description. A purchase shows the amount paid using merchant credit when applicable. The authenticated endpoint is `GET /api/v1/payments/merchant/history` and returns up to 25 entries.

### 31. Find and confirm the transfer recipient

Enter an exact username or CrowPay ID in **Send money**. The authenticated `GET /api/v1/payments/p2p/recipient?query=...` endpoint returns the public ID and username of an eligible recipient. It excludes the caller and blocked accounts. The review shows both fields before confirmation, and the payment service checks the recipient again when it books the transfer.

### 32. Manage platform operations

The administrator profile can review merchant applications, block and unblock accounts and merchants, issue and block vouchers, inspect journal transactions, and read administrative events. Blocking a user revokes refresh sessions and invalidates existing access tokens. A blocked merchant is excluded from checkout and cannot receive new payments or issue payment requests. Merchant credit stays available for the same merchant after unblocking.

Administrators can change individual, rolling 24-hour, and rolling 30-day limits independently for peer transfers and merchant payments. Merchant payments initially use 500, 1,000, and 5,000 EUR. Peer transfers use the configured application defaults until an administrator saves overrides. Changes apply to new payments. A replay of an already committed payment returns its existing receipt.

The authenticated administration API exposes `/api/v1/admin/overview/{section}`, account and merchant block controls, and `/api/v1/admin/payment-limits`. Block and limit changes record the administrator, target, time, and settings. The voucher and merchant review views use the established issuance and review APIs.

All 30 PostgreSQL backend tests passed. The frontend build and ESLint passed. A signed-in check through Vite retrieved the merchant history, rejected self-lookup, and denied administration access to the regular demo account.

### 33. Introduce the redesigned payment interface

The approved mockup became a responsive, forest-green dashboard with dedicated views for wallets, transfers, checkout, activity, requests, and account details. Administrators retain a separate navigation entry. Personal and merchant balances use distinct green cards, and recent payments and transfers appear on the wallet view.

Transfer and checkout reviews show the payee, payment source, and total before submission. The checkout estimates the split from the last loaded balances, and the receipt uses the split returned by the payment API. The primary confirmation button includes the amount. Transfer and checkout validation retain the entered values and show errors beside the affected field.

The frontend build and ESLint passed. A local browser check verified the wallet and activity navigation, transfer validation, the checkout review and its amount-specific button, and preservation of the entered amount when returning to edit. [Design mockup](docs/mockups/crowpay-ui.html)

### 34. Add icons to navigation and payment receipts

CrowPay uses Lucide React icons beside visible navigation labels and the payment success message. The icons help readers scan the menu and recognise a completed payment. Assistive technology reads the existing text labels.

The production build and ESLint passed.

### 35. Complete account access and security screens

Visitors can create an account or start password recovery from the sign-in page. The signed-in **Account** view supports email verification and password changes. A successful password change returns to sign-in because the server revokes existing sessions. Start the backend with the `local-mail` profile to use simulated verification and recovery. Recovery codes are delivered to the local test mailbox described in milestone 10.

### 36. Describe the API and generate frontend types

[The OpenAPI contract](docs/openapi.yaml) documents the application endpoints, authentication, cookies, CSRF, payment idempotency, and response schemas. The React session service imports generated types for account, wallet, merchant, and payment data. After editing the contract, run `npm.cmd run api:types` from `frontend`. The generator and its compatible TypeScript version run independently of the frontend compiler.

### 37. Exercise customer, merchant, and administrator flows in a browser

The Playwright suite uses Microsoft Edge, a separate Vite server, and a backend backed by a disposable PostgreSQL database. The suite covers registration, local email verification, password changes and recovery, merchant approval, insufficient funds, voucher redemption, duplicate payment confirmations, transfers, and account blocks.

From the project root, with the backend's JDK and `DB_PASSWORD` available, run `./scripts/test-e2e.ps1`. Set `CROWPAY_PG_BIN` if the PostgreSQL tools are installed outside the default PostgreSQL 19 directory. The PostgreSQL user needs permission to create a temporary database. [Browser test scenarios](frontend/e2e/crowpay.spec.ts) · [Test runner](scripts/test-e2e.ps1)

The production build, ESLint, OpenAPI type generation, and both Edge browser scenarios passed. The payment scenario sends two concurrent confirmations for a pending request, compares the receipts, and verifies that the buyer was charged once before completing a transfer in the browser.

### 38. Make the CrowPay demo reproducible

The `demo` Spring profile initializes five verified accounts in a dedicated local PostgreSQL database. The scenario starts with personal and Loop Meadow balances backed by balanced ledger postings, a pending payment request, a pending merchant review, and two single-use vouchers. This gives each walkthrough the same starting point and keeps demo changes separate from the development database.

The database script requires an explicit reset and checks the database name and its demo marker. The demo backend uses port 8083 and a separate frontend on port 5188. The [demo quickstart](docs/demo-quickstart.md) documents the credentials, scenario, and reset.

A local API check signed in with all five accounts, found the pending merchant and payment request, confirmed the €30 payment using €25 in merchant credit and €5 from the personal wallet, and verified that each voucher could be redeemed only once. Running setup again preserved the changed data. Resetting and restarting restored the starting balances, pending request, and both vouchers.

An Edge check verified demo sign-in, session restoration after reloading with the secure HttpOnly refresh cookie, and sign-out. The frontend build and ESLint passed.

The [test documentation](test.md) groups the recorded results by feature and includes the demo checklist, reproduction steps, and screenshots from the earlier merchant review run. Relative file links and the section anchor were checked after reorganizing the page.

### 39. Publish the CrowPay project guide

The [project guide](docs/crowpay.md) brings together local setup, customer and merchant workflows, administration, the API, architecture, and security. It gives new readers an entry point from the README and links to the existing demo and test instructions. The section anchors, relative links, and listed API routes were checked against the workspace.

### 40. License CrowPay under MIT

The [MIT License](LICENSE) records the project's reuse terms and names Melanie S. as the copyright holder. The standard license text and the links from the README and project guide were verified.

### 41. Add the crow to the CrowPay wordmark

A dark green crow on a mint circle appears beside the CrowPay name on the sign-in screen and in the dashboard. The silhouette gives the wordmark a recognizable symbol while the visible name supplies its accessible text. The frontend build and ESLint passed.

The [Crow icon](https://fontawesome.com/icons/crow?f=classic&s=solid) by Fonticons, Inc. is part of Font Awesome Free and licensed under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/).

### 42. Add privacy information and a profile download

The local [privacy notice](frontend/public/privacy.html) explains account and payment data, session cookies, storage, and how to raise a request with the instance operator. Readers can open it from the footer, registration, and checkout. The Account view downloads the five profile fields shown in the UI as JSON. This gives users a copy of their visible profile data without putting credentials or other account records in the file.

The frontend build and ESLint passed. An Edge check with a mocked API opened the notice from all three locations and verified the downloaded file name and its exact JSON fields. See the [privacy deployment notes](docs/crowpay.md#privacy) for open work.

### 43. Add the merchant area and URL navigation

React Router gives dashboard views their own URLs. The merchant area uses Ant Design for cards, inputs, and status tags, and React Hook Form validates the company name before submission. The merchant area loads on demand and uses CrowPay's green theme.

A customer can apply from the browser and refresh the application status after an administrator reviews it. Approved merchant owners and managers can see the company wallet balance and all-time completed payment turnover. The API scopes both figures to the caller's merchant membership and uses the existing wallet and payment records. [Merchant workflow](docs/crowpay.md#common-tasks) · [API contract](docs/openapi.yaml)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The merchant scenario covered application validation, approval, restricted overview access, balance and turnover after payments, browser back and forward, and reloading the merchant URL.

### 44. Simulate voucher purchases from the wallet

Customers can open **Get a voucher**, choose CrowPay or an approved merchant, and select €10, €25, €50, or €100 using keyboard-accessible amount cards. The purchase creates a 30-day, single-use code and offers to place it in the existing redemption form. The wallet changes only after redemption. The API reuses voucher validation, code generation, and hash storage so that simulated purchases and administrator-issued vouchers follow the same redemption rules. [Voucher workflow](docs/crowpay.md#common-tasks) · [API contract](docs/openapi.yaml)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The voucher checks covered all four amount cards, a merchant purchase in the browser, a personal top-up through the API, separate balances, and rejected code reuse. The tests used a separate frontend port and a disposable PostgreSQL database.

### 45. Improve voucher code readability and copying

The purchase result displays the code in a bordered panel with larger monospaced text that wraps on narrow screens. **Copy code** writes the complete value to the clipboard and confirms success. If clipboard access fails, the code remains selectable. The frontend build, ESLint, and both Edge tests passed. The payment scenario compared the clipboard value with the code entered in the redemption form.

### 47. Simulate merchant bank verification and payouts

Approved merchant owners can verify a fictional business account with a test code and simulate paying funds out of the company wallet. No real bank details are collected. The payout debits the company wallet and credits a ledger settlement account in the same transaction. Merchant turnover remains the sum of completed customer payments. Retrying the same payout request returns the original receipt without charging the wallet again. [Merchant workflow](docs/crowpay.md#common-tasks) · [API contract](docs/openapi.yaml)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The payment scenario checks owner-only access, verification before payout, insufficient funds, a successful payout, unchanged turnover, and concurrent retries returning one receipt and one debit.

### 46. Enlarge the CrowPay wordmark

The crow and wordmark are larger at the top left of the sign-in screen and dashboard. The lettering scales with the viewport. The frontend build passed.

### 48. Enter demo bank details from a fictional card

The merchant payout area displays a fictional bank card with an account holder and a deliberately invalid demo IBAN. The owner transcribes these details before requesting a verification code. The frontend and backend accept only the card's demo values, and the form does not persist the entered details. This models bank onboarding before payout. OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The browser test checked incorrect card details, then verified the account with matching details and completed a simulated payout.

### 49. Prototype a consistent wallet and payment interface

The [interactive mockups](docs/mockups/crowpay-experience.html) cover the wallet, voucher purchase and redemption, payment review, and merchant payouts with shared sample data. The [interface review](docs/mockups/crowpay-experience-review.md) records the design decisions and proposed implementation priorities. Edge checks covered the main interactions, focus between screens, and horizontal overflow at 320 and 768 px. Four representative text and surface color pairs exceeded 4.5:1 contrast.

### 50. Apply the interface proposals to CrowPay

The wallet distinguishes personal funds, merchant credits, open payment requests, and recent activity. Voucher purchase shows a summary next to the amount cards. Direct merchant checkout and payment request review share a funding breakdown and show the estimated remaining personal balance when available. Completed requests display the actual payment split and ledger reference returned by the API. Merchant payouts guide the owner through account details, verification, and payout with inline errors and step indicators. The shared styles align control heights, card radii, focus feedback, and color roles across the updated views. [Project guide](docs/crowpay.md)

Live demo checks in Edge covered all four views at 320 px without horizontal scrolling and verified that editing a checkout kept its amount after payment review.

The frontend build, ESLint, and both automated Edge scenarios passed. The payment scenario checks the wallet request panel, balance estimates and actual receipt, voucher summary, and the active payout step.

### 51. Add company transaction history

Approved merchant owners and managers can review incoming payments and simulated payouts together under **Merchant → Transaction history**. The app filters by transaction type and inclusive UTC dates. Each entry expands to show the customer or fictional payout destination, amount, and the stored payment or ledger references. The API scopes queries to the caller's company and returns up to 25 entries per page. This keeps bookings traceable after the original confirmation page is closed. [Merchant workflow](docs/crowpay.md#common-tasks) · [API contract](docs/openapi.yaml)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The payment scenario checks the transaction list, type and date filters, payout details, and denied access for an unrelated customer. A local demo check also confirmed that the endpoint responds through the frontend proxy.

### 52. Document the complete demo payment flow

The [CrowPay guide](docs/crowpay.md) explains the three balance types and walks readers through a split payment, company wallet credit, simulated payout, and transaction receipt. It reflects the current role permissions, frontend stack, and ledger behavior. All 30 local links and 11 listed API methods were checked, and the walkthrough was compared with the seeded demo balances and current interface labels.

The [demo walkthrough](docs/crowpay.md#demo-walkthrough) includes four screenshots from the actual application. They document the wallet, payment review, demo bank card, and transaction history after a payout. The screens were captured and reviewed in Edge using a disposable database seeded with the standard demo fixtures.

### 53. Organize documentation around reader tasks

The [documentation index](docs/crowpay.md) separates the guided tutorial, how-to guides, reference, and explanation. The tutorial keeps the four demo captures. The [contribution guide](CONTRIBUTING.md) records the maintenance process, and the [changelog](CHANGELOG.md) summarizes unreleased changes. Internal links, screenshot paths, and API routes were checked against the repository and OpenAPI contract.

The [Mermaid diagrams](docs/explanation/diagrams.md) show how CrowPay's runtime components connect, how the wallet and ledger data relate, and how payment confirmation and simulated payouts are booked. All four diagrams were parsed and rendered in Edge.

### 54. Simulate personal bank deposits and withdrawals

Customers can verify one fictional personal bank account with a test code, simulate deposits and withdrawals, and review the resulting ledger references in their wallet's bank history. This adds a bank funding and withdrawal path alongside voucher redemption. Verification state and transaction records are scoped to the customer. Wallet updates and postings commit together, and matching request retries return the original receipt. [Customer bank instructions](docs/how-to/operate-crowpay.md#use-the-simulated-personal-bank-account)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The payment scenario checks verification, deposits, withdrawals, insufficient funds, and a concurrent retry with a single credit.

### 55. Compare stored balances with the ledger

Administrators can run a read-only reconciliation of personal wallets, company wallets, and merchant credit. The report counts discrepancies and lists them first. An expanded row visualizes the saved balance minus the ledger total and shows the underlying entries with dates and posting references. Missing ledger accounts are reported separately from balances with no postings. [Administration guide](docs/how-to/operate-crowpay.md#more-customer-merchant-and-admin-tasks)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The browser test checks denial for a customer, a clean report after bookings, and a €5.00 discrepancy introduced in the disposable test database. It verifies that reconciliation leaves the tested balance unchanged. The running demo reported zero discrepancies across nine balances.

The [ledger review mockups](docs/mockups/crowpay-ledger-review.html) propose a compact report, a discrepancy filter, and a dedicated booking detail view. The prototype was checked in Edge, including keyboard focus and the layout at 320 px. These interface changes are proposals.

### 56. Apply the responsive ledger reconciliation design

The report shows checked, matching, and discrepant balances in summary cards. The discrepancy filter applies before pagination, and opening a balance shows a separate detail view with the calculation and posting entries. Returning preserves the filter and restores focus to the inspected row. The layout wraps balance rows on tablets and stacks the summary and comparison cards on narrow screens. Both Edge scenarios, the frontend build, ESLint, and OpenAPI type generation passed. The report and detail layouts were checked in Edge at 1440, 768, and 320 px with no horizontal scrolling.

### 57. Show the signed-in account in navigation

The sidebar shows the current username and account role. Merchant accounts also show their company and application status when pending or rejected. This helps testers distinguish the demo accounts without opening Account. The frontend build and ESLint passed. Edge verified all five demo accounts and checked that signing out removes the identity display at desktop, tablet, and mobile widths.

### 58. Credit personal wallets manually

Administrators can find a customer by exact username or CrowPay ID, review an amount and reason, and confirm a simulated credit. The wallet update, ledger posting, receipt record, and audit event commit together. Matching retries return the original receipt, while changing the details for an existing request ID is a conflict. [Administration guide](docs/how-to/operate-crowpay.md#more-customer-merchant-and-admin-tasks)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The browser test checks the review, confirmed credit, audit record, and clean reconciliation. Concurrent retries produce one credit and one audit event, and a regular customer cannot credit a wallet.

### 59. Unify personal transaction activity

The Activity view combines incoming and outgoing transfers, merchant purchases, voucher redemptions, simulated bank movements, and manual credits. It supports transaction type and inclusive UTC date filters, with up to 25 entries per page. Expanded entries show the source or destination and stored references, including the actual funding split for merchant payments. Internal adjustment reasons remain in the admin audit log, and company activity is available under Merchant. [Activity instructions](docs/how-to/operate-crowpay.md#more-customer-merchant-and-admin-tasks)

The frontend build, ESLint, OpenAPI type generation, and both Edge scenarios passed. The payment scenario checks all five transaction types, date and type filters, the original ledger reference for an admin credit, and transaction isolation between customers.

### 60. Add payment request statuses and cancellation

Customers and merchants can see whether each payment request is pending, completed, or cancelled. Merchant owners and managers can withdraw pending requests for their company. Payment and cancellation lock the same database row, and a database constraint forbids saving both a payment and a cancellation on the same request. [Payment request instructions](docs/how-to/operate-crowpay.md#more-customer-merchant-and-admin-tasks)

OpenAPI type generation, the frontend build, ESLint, and both Edge scenarios passed. The payment scenario checks merchant cancellation in the browser, denial for customers, retries, and simultaneous payment and cancellation. It checks that both views report the same final status and that only a completed request changes balances and appears as a payment in Activity.

### 61. Accept the simulated MVP with fresh demo data

The acceptance runner seeds a disposable test database from the standard demo fixtures so it can reproduce the customer, merchant, and administrator journey independently of the local demo. The acceptance checks connect each transaction to the balances, status, and history visible to the affected accounts.

The Edge acceptance run and both regular browser scenarios passed, along with the frontend build and ESLint. The acceptance run verified vouchers, a transfer, a completed and a cancelled payment request, a simulated payout, and six balances matching the ledger with zero discrepancies. [Results and screenshots](test.md#mvp-acceptance-results)

### 62. Align the documentation with the MVP

The documentation index now maps each reader goal to its tutorial, how-to guide, reference, or explanation. It links to the MVP acceptance screenshots and reproduction steps. The API reference and Mermaid diagrams cover request cancellation and the final request states, and the changelog records the completed MVP features. Relative file links and section anchors were checked, and the documented routes were compared with OpenAPI. [Documentation index](docs/crowpay.md)

### 63. Keep local workspace files out of Git

The root ignore rules cover local environment files, IDE metadata, logs, test reports, and saved Playwright sessions across the repository. Environment templates remain visible. The rules also exclude the root `Query.sql` scratch file because the local setup guide already covers creation of the development database. Git checks verified that the rules exclude local artifacts while keeping source files, migrations, lockfiles, and documentation assets visible. [Local setup](docs/how-to/run-locally.md)

### 64. Extend the sidebar and add a shared footer

The desktop sidebar background extends to the end of long pages, while the navigation remains visible during scrolling. On mobile, the navigation sits above the content. The login and signed-in routes share a footer with privacy, cookie, legal notice, demo use, documentation, and project support links.

The frontend build, ESLint, and both regular Edge scenarios passed. The browser checks covered footer visibility at 320, 768, and 1440 px, and the full-height sidebar on long pages at desktop and tablet widths. All four local footer destinations were opened in Edge, and the README preview was refreshed from the running demo.

### 65. Add a short project overview

The short README gives readers a quick view of CrowPay's roles, demo setup, and key resources. Its local links and screenshot path were checked, and the sample balances were compared with the demo quickstart. [Short README](README.md)

### 66. Review test results in a local dashboard

The [test dashboard](test.md#local-test-dashboard) combines Maven and Playwright reports so contributors can find individual failures and see when each group last ran. Regression and acceptance runs now write separate JUnit files. The generated HTML stays local. Edge checks covered search, status and group filters, expanded details, five screenshot previews, and layouts at 320, 768, and 1440 px. The frontend build and ESLint passed.

### 67. Bring everyday payments into the wallet

The wallet now puts transfers, requests and simulated bank actions next to the personal balance. Customers can hide balances or select a recent recipient to start another transfer. The main navigation moves from the header to the bottom of the screen at 800 px and below so it stays within reach.

The frontend build, ESLint and both Edge regression scenarios passed. [Responsive checks](test.md#everyday-payments) covered six widths from 320 to 1440 px. They exposed a development toolbar covering the Wallet button, so the floating toolbar is disabled.

### 68. Show how the wallet works across screen sizes

The README now pairs the desktop preview with tablet and mobile screenshots so readers can compare navigation before running the demo. The quickstart explains how the first payment uses both balances. We verified the local file paths and screenshot dimensions and checked the payment split against the first payment tutorial.

### 69. Make the full README easier to find

The [short README](README.md) now links to the full guide above the wallet preview so readers can reach setup instructions without scrolling. We checked both README links and the local paths in the short guide.

### 70. Use the short overview as the GitHub landing page

The [project overview](README.md) now opens directly on GitHub so visitors can see the wallet and try the demo quickly. The detailed guide remains in README.full.md. We checked the links between the two files and verified the updated development history and password recovery links.

### 71. Publish test results on GitHub Pages

The [test workflow](.github/workflows/tests.yml) runs Maven, ESLint, a production build and two Playwright suites. The [public dashboard](https://trancemeli.github.io/CrowPay/) lets visitors inspect test results without running the project. Only main can publish. We checked the export with a synthetic failure, verified that its diagnostic message stayed local and confirmed that the site contained only HTML and five documented demo images.

### 72. Show release criteria and test history

The [dashboard](https://trancemeli.github.io/CrowPay/) now shows release criteria, first-pass rates, flaky tests and up to 20 published attempts. This makes incomplete runs visible even when the reported cases all passed. CI checks the production frontend build, runs the dependency audit alongside Maven and verifies the published site after deployment. See the [test scope and limits](test.md#release-criteria).

Local checks covered six payment unit tests, three gate tests, sign-in accessibility, keyboard access, layout and performance in Edge. A synthetic failure blocked the release and its diagnostic text stayed out of the public export.

### 73. Verify financial integrity under concurrent writes

The [financial integrity suite](test.md#financial-integrity) checks that simultaneous actions cannot spend the same funds twice. A separate PostgreSQL schema lets transactions commit across threads. Every scenario checks stored balances against the ledger, checks for negative balances and verifies both sides of each posting.

All ten scenarios passed locally. With €50 available, exactly 50 of 100 simultaneous €1 transfers succeeded. Reconciliation identified a deliberately introduced €1 difference before rollback. The release rules rejected missing, duplicate, skipped, flaky and failed results. Edge checks covered the dashboard cards and filtered test list at 320, 768 and 1440 px.

### 74. Measure payment latency under concurrent load

The [k6 suite](test.md#payment-load-with-k6) measures API latency and throughput while 1, 5 and 10 clients share one wallet. The dashboard and Actions summary show each stage separately so slow writes remain visible. Missing results, excessive latency, errors and reconciliation failures block release.

The local run passed 640 response checks and reconciled 160 transfers after 160 retries. Five release-rule tests passed. Edge verified the three load cards and existing test filters at 320, 768 and 1440 px.

### 75. Measure backend coverage with JaCoCo

The [coverage panel](https://trancemeli.github.io/CrowPay/#coverage) shows which Java code the Maven suite exercises. The first local run passed 40 tests and covered 798 of 1,139 lines and 150 of 307 branches. Customer banking and merchant payouts each had 42 missed lines in their main service class. These figures exclude the separate servers used for browser and load tests.

We checked the package totals against the XML report and tested aggregation with unequal package sizes. Edge verified the ten largest class gaps and responsive layout at 320, 768 and 1440 px. [Report scope and reproduction](test.md#backend-coverage)

### 76. Close banking and payment coverage gaps

The [21 new PostgreSQL integration cases](test.md#banking-and-payment-regression-cases) exercise the customer bank account, merchant payouts, manual credits, both transaction histories and rejected payments. They verify balances, receipts, audit entries and authorization, including retries with conflicting data. The dashboard now expects 51 general backend tests and ten financial integrity tests.

All 61 Maven tests passed locally with no skips. With the same 1,139 executable lines, JaCoCo recorded 1,004 covered lines (88.1%) and 249 of 307 branches (81.1%). All six dashboard and release-rule tests passed, including a check that a missing backend result blocks release.

### 77. Exercise voucher rules and enforce the backend coverage floor

Seven [voucher lifecycle tests](test.md#voucher-lifecycle) cover issuance, simulated purchases, redemption, blocked accounts and merchants, and invalid input. They increased voucher line coverage from 67 of 97 lines to 97 of 97. The complete Maven suite passed all 68 cases and covered 1,034 of 1,139 backend lines (90.8%).

Maven verification and the dashboard now require 80% backend line coverage to prevent regressions. An isolated Maven check rejected empty execution data. Dashboard tests accepted 80% and rejected 79.99% and missing or inconsistent counters. Per-area targets remain advisory.
