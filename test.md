# CrowPay tests

This document records backend integration tests, browser scenarios, and local smoke checks for CrowPay.

## GitHub Actions and Pages

The [workflow](.github/workflows/tests.yml) runs on pushes and pull requests to main and supports manual runs. It uses Java 21, Node.js 24 and PostgreSQL 18 on Ubuntu. Each end-to-end suite creates its own database. The database password belongs only to the temporary service.

The [public dashboard](https://trancemeli.github.io/CrowPay/) links to its Actions run and commit. Main runs publish diagnostic results even if a gate blocks release. Pull requests get a summary and a sanitized HTML artifact retained for 14 days. The Pages smoke check verifies the commit, run and five images after publication.

## Release criteria

| Decision | Meaning |
| --- | --- |
| Ready | All required checks passed on the first attempt. |
| Review | A browser suite needed a retry, or this is a local snapshot without CI evidence. |
| Blocked | A check failed, a required report is missing or incomplete, a test was skipped, or a budget was exceeded. |

CI checks tracked files for selected credential patterns, runs ESLint and TypeScript, unit tests and the production build, then runs Maven and the npm audit in parallel. High or critical npm findings block the workflow. The credential patterns are limited and the npm audit does not cover Maven dependencies.

The expected minimum is six payment unit tests, 58 general backend cases, ten financial integrity cases, two Chromium regression scenarios, one Chromium acceptance journey and nine sign-in checks across Chromium, Firefox and WebKit. Seven reporting and release-rule tests and the k6 workload run separately. Sign-in checks use the built frontend with an unauthenticated API stub. They check keyboard focus, three viewport widths and critical axe violations. Chromium measures initial LCP below 2.5 seconds and cumulative unexpected layout shifts below 0.1. Firefox and WebKit check input visibility within 2.5 seconds. These are lab checks. Screen reader usability and visual review remain separate tasks.

One failed browser suite can run again against a new database. A case that fails and then passes counts as **Flaky**. Test time sums individual durations from final reports. History uses the previous Pages snapshot and keeps up to 20 attempts. The trend starts over if that snapshot is unavailable. Raw reports, traces, failure screenshots and diagnostics stay out of uploaded artifacts. The gallery uses only versioned demo images.

This simulation deploys the report only. Application staging, production promotion, manual approval and rollback would need separate hosting and release controls.

## Backend coverage

Run the complete Maven suite in `backend/backend` with the test database configured. On Windows, run `./mvnw.cmd clean verify`. JaCoCo 0.8.16 instruments CrowPay classes in the test JVM and writes `target/site/jacoco/index.html` and `jacoco.xml`. Return to the repository root and run `./scripts/test-dashboard.ps1`. A focused Maven run replaces the local coverage data with its own results. Use the complete suite for comparisons.

The [dashboard](https://trancemeli.github.io/CrowPay/#coverage) reports line, branch, method and class coverage. Each area combines the executable lines across its Java subpackages. The ten largest class gaps are ordered by missed lines. Published runs retain up to 20 line coverage readings, omitting runs without a measurement.

**Required minimum: 80% of executable backend lines.** Maven applies the JaCoCo bundle check during `verify`. CI requires both report files. The dashboard compares the exact covered and total line counts before rounding. Missing coverage blocks CI, and 79.99% fails even if the display rounds to 80.0%. Individual package goals remain advisory. For focused tests, use the Maven `test` phase.

The Actions summary includes the totals and area breakdown. Download the `jacoco-backend-<attempt>` artifact within 14 days, extract it and open `index.html` for line-level details. Pages receives aggregate counts and class names only. Browser tests and k6 run against separate JVMs. Frontend coverage is outside this measurement.

### Voucher lifecycle

The [seven additional cases](backend/backend/src/test/java/com/example/backend/voucher/VoucherLifecycleTests.java) exercise the controller directly with fixture principals, Jakarta validation and real PostgreSQL transactions. They verify top-up defaults, explicit merchant assignment, one-time redemption, blocking, purchase and redemption by different users, invalid destinations, batch and expiry limits, and input validation. They also check that the response prevents caching and that text representations conceal codes.

The first full verification with these cases passed 68 backend tests. Voucher line coverage increased from 69.1% to 100% (97 of 97 lines). Overall line coverage reached 90.8% (1,034 of 1,139 lines).

### Banking and payment regression cases

These 21 additional tests use PostgreSQL. The service tests roll back their fixtures. The HTTP test removes its registered user after checking the responses. The separate financial integrity suite checks outcomes across committed transactions.

Before the voucher additions, the full local suite passed all 61 backend tests. Line coverage increased from 70.1% to 88.1%, branch coverage from 48.9% to 81.1%, method coverage from 66.0% to 81.5% and class coverage from 74.8% to 88.8%. The measurement includes the same 143 production classes in both runs.

| Suite | Cases | What the tests verify |
| --- | ---: | --- |
| [Customer banking](backend/backend/src/test/java/com/example/backend/wallet/CustomerBankTests.java) | 4 | Active accounts, verification code expiry and reuse, deposit and withdrawal retries, and overdraft rejection |
| [Merchant payouts](backend/backend/src/test/java/com/example/backend/merchant/service/MerchantPayoutTests.java) | 3 | Owner permissions, fictional card details, verification, company balance and payout receipts |
| [Manual credits](backend/backend/src/test/java/com/example/backend/administration/service/ManualCreditTests.java) | 4 | Recipient eligibility, administrator permissions, ledger reconciliation, a single audit event on retry and conflicting request data |
| [Customer and merchant history](backend/backend/src/test/java/com/example/backend/wallet/ActivityHistoryTests.java) | 5 | Shared posting references for split payments, private notes, UTC day boundaries, invalid filters and pagination across 26 sales |
| [New customer HTTP access](backend/backend/src/test/java/com/example/backend/auth/RegistrationHttpTests.java) | 1 | Authentication, empty histories, an unverified bank account and cache prevention across five routes |
| [Payment failures](backend/backend/src/test/java/com/example/backend/payment/PaymentFailureTests.java) | 4 | Self-transfers, changed recipients, checkout limits, insufficient funds, cancellation ownership and finality |

## Payment load with k6

Run `./scripts/test-e2e.ps1 -LoadTest` from the root with the browser test prerequisites, including PostgreSQL, Java and `DB_PASSWORD`. Then run `./scripts/test-dashboard.ps1`. The runner downloads the official k6 1.6.1 archive for Windows or Linux x64 and verifies its SHA-256 checksum. It starts Spring on loopback with a disposable database, seeds demo accounts and removes the database after the run. No live service URL is accepted.

The [workload](scripts/load/payments.js) uses a shared authenticated demo session. Login and recipient lookup occur before timing starts. Each virtual client runs ten cycles with a 350 ms pause per cycle. A cycle reads the wallet, sends €0.01 to demo-sam, repeats the same request key and reads the transfer history. The three stages use 1, 5 and 10 clients in that order. Each has a 60-second limit.

| Required per stage | Threshold |
| --- | --- |
| Requests and valid responses | 40, 200 and 400 respectively |
| HTTP errors and failed checks | Zero |
| Overall and original transfer p95 | Both below 500 ms |
| Overall p99 | Below 1,000 ms |

These are initial CI budgets. The short run measures contention on one account. Host speed, connection reuse and JVM warm-up affect the results. It cannot establish production capacity. The p95 value describes the response time at the 95th percentile.

The [database check](scripts/load/verify.sql) requires 160 distinct one-cent transfers, balances of €73.40 and €21.60 and agreement between every wallet and its ledger. Only aggregate metrics enter the report. The 640 k6 checks appear separately from the JUnit test count. Missing stages or a failed check block release.

## Financial Integrity

The [Spring integration suite](backend/backend/src/test/java/com/example/backend/payment/FinancialIntegrityTests.java) uses a uniquely named PostgreSQL schema. Flyway initializes it and the suite drops it after the run. The test database user needs permission to create schemas. Each race starts on a shared signal. The connection pool limits simultaneous database operations.

| Scenario | Expected result |
| --- | --- |
| Two €80 transfers from €100 | One succeeds and €20 remains. |
| Duplicate submission | Both callers receive the same receipt for one booking. |
| Lost response | After the first result is discarded, a retry returns the original posting. Reusing the key with a different amount fails. |
| Failure after posting | The debit, credit, ledger rows and transfer roll back together. The key can be reused. |
| 100 concurrent €1 attempts from €50 | Exactly 50 succeed and 50 fail for insufficient funds. |
| Two voucher redemptions | Exactly one €25 credit is posted. |
| Pay and cancel concurrently | One final decision commits and the balances reflect it. |
| Unauthorized confirmation | A different customer cannot pay a pending request. |
| Wrong merchant | A purchase cannot use credit from a different shop. |
| Reconciliation | The service identifies the wallet with a deliberately introduced €1 discrepancy. The test rolls back that change. |

After each case, the suite checks all wallet and merchant credit balances, reconciles them against the ledger and checks that every transaction has two balanced entries. The lost-response test simulates a discarded service result. The concurrency test checks correctness under contention and does not measure throughput.

Run `./mvnw.cmd "-Dtest=FinancialIntegrityTests" test` from `backend/backend` with the test database configured. The [dashboard gate](scripts/quality-gates.mjs) requires one passing report per named scenario. Missing, duplicate, skipped, flaky or failed results block release even if the other tests pass. Use **View financial test details** to filter the test list. A failed gate still permits publication of the diagnostic report.

## Local test dashboard

From the project root, run `./scripts/test-dashboard.ps1` and open `test-dashboard.html` in a browser. Regenerate it after each test run. The file stays local because a failure message can contain test data.

With Node.js 24 and dependencies installed, run `npm test`, `npm run build` and `npm run test:quality` in `frontend` for the payment and Edge sign-in checks. Run `node --test scripts/quality-gates.test.mjs` from the root to check release decisions. Regenerate the dashboard after [browser regression](#automated-browser-scenarios) and [MVP acceptance](#mvp-acceptance-with-fresh-demo-fixtures). Expand a test for its timestamp and any local diagnostics. Local Playwright HTML reports under `frontend/playwright-report/*.xml-html` can contain sensitive traces and must stay local.

## Everyday Payments

Edge viewport checks covered Wallet, Send, Activity and Requests at 320, 390, 768, 820, 1024 and 1440 px. Each route opened without horizontal overflow. The browser regression suite also checks balance visibility and the selected bank action at 320, 768 and 1440 px.

The MVP acceptance run passed with fresh demo fixtures. After a transfer, selecting **demo-sam** under **Send again** filled the recipient field and left the amount empty.

[Desktop](docs/screenshots/crowpay-preview.png) · [Tablet](docs/screenshots/everyday-tablet.png) · [Mobile](docs/screenshots/everyday-mobile.png)

## Recorded verification

The results below come from separate milestone runs. Use the [reproduction steps](#reproduce-the-runs) to run the checks against your local checkout.

| Area | Recorded result |
| --- | --- |
| MVP acceptance | One automated Edge journey passed with fresh demo fixtures. Six balances matched the ledger with zero discrepancies. |
| Isolated demo | Five account logins, a split payment, one-time voucher redemption, and reset verified through the API. Sign-in, session restoration, and sign-out verified in Edge. |
| Account access and payments | Two automated Edge scenarios passed against a disposable PostgreSQL database. |
| Merchant history, recipient lookup, and administration | All 30 backend tests passed. |
| Merchant application review | All 18 backend tests passed. Maven Surefire recorded zero failures, errors, or skipped tests. |

### MVP acceptance results

The 10 December 2026 run used the standard demo fixtures in a disposable PostgreSQL database and captured the screens at a desktop viewport width of 1440 px. The two regular Edge regression scenarios also passed.

| Workflow | Verified result |
| --- | --- |
| Personal top-up and merchant voucher | The €10.00 CrowPay voucher raised Alex's personal balance from €75.00 to €85.00. The €25.00 Loop Meadow voucher increased only the merchant credit. |
| Transfer | Alex sent €10.00 to Sam. Sam's wallet showed €30.00. |
| Complete a payment request | The €30.00 request was paid entirely from Loop Meadow credit. Alex ended with €75.00 in the personal wallet and €20.00 in Loop Meadow credit. The payment reference matched in the receipt, Activity, and company history. |
| Cancel a payment request | The merchant cancelled a separate €8.00 request. Both views showed Cancelled, the pay action disappeared, and the database contained no payment for the request. |
| Simulate a merchant payout | Verification with the fictional bank details unlocked the €12.00 payout. Loop Meadow retained €18.00 in the company wallet, and company history showed the incoming €30.00 and outgoing €12.00. |
| Reconcile the ledger | The administration view reported six checked balances, six matches, and zero discrepancies. |

During setup, the browser checks were narrowed to the intended wallet and payout controls, and the verification form now takes its test details directly from the demo card. The rerun passed without changes to application behavior. [Reproduce the acceptance run](#mvp-acceptance-with-fresh-demo-fixtures)

### Demo walkthrough checklist

- [x] Sign in with all five demo accounts and locate the pending Story Lantern application.
- [x] Confirm the €30 Loop Meadow request and verify that the receipt uses €25 in merchant credit and €5 from the personal wallet.
- [x] Redeem both vouchers once and verify that a second attempt for either returns HTTP `409`.
- [x] Rerun setup and verify that it preserves the current data. Reset and verify that the starting balances, pending request, and both vouchers return.
- [x] Sign in through Edge, reload with the secure HttpOnly refresh cookie, and sign out.

[Demo accounts and reset instructions](docs/demo-quickstart.md)

## What each test checks

### Milestone results

The payment request cancellation milestone passed both Edge scenarios against a disposable PostgreSQL database. The payment scenario checks cancellation in the merchant UI, the cancelled status in the customer UI, and rejection of unauthorized cancellation and payment after cancellation. It sends payment and cancellation requests in parallel and checks that one succeeds, the other returns HTTP 409, both lists agree on the final status, and balances and Activity reflect that outcome. [Browser test scenarios](frontend/e2e/crowpay.spec.ts)

The responsive ledger reconciliation milestone passed both Edge scenarios. The discrepancy scenario checks filtering, detail navigation, focus restoration, and horizontal overflow at 1440, 768, and 320 px. A separate live demo check verified the clean report and empty filtered view at those widths.

The ledger reconciliation milestone passed both Edge scenarios. The payment scenario checks a clean report and denial for a customer, then introduces a €5.00 wallet discrepancy in the disposable database. The admin view shows €30.00 saved, €25.00 calculated, and €5.00 difference with the underlying ledger entries. Running the check leaves the stored amount unchanged.

The customer bank account milestone passed both Edge scenarios. The payment scenario verifies the fictional account in the browser, deposits and withdraws funds, and checks the wallet balance and history. API checks reject transactions before verification and withdrawals above the available balance, and confirm that concurrent retries return the same receipt and credit the wallet once.

The company transaction history milestone passed both Edge scenarios. The payment scenario checks that two sales and two payouts appear, the payout filter hides sales, clearing it restores the full list, and an expanded payout shows its original posting ID. API checks cover inclusive UTC dates, inverted date ranges, and access denied for an unrelated customer.

The interface rollout passed the frontend build, ESLint, and both Edge scenarios. The browser checks cover the wallet request panel, a payment estimate before confirmation, the actual paid split after confirmation, the voucher summary, and the active verification step. A separate live demo check verified the revised layouts at 320 px and that editing a direct checkout retains the entered amount.

The demo bank card milestone passed both Edge scenarios. The payout flow checks the displayed holder and IBAN, verifies rejection of mismatched details through the browser and API, and continues through verification and payout with matching demo details.

The merchant payout milestone passed both Edge scenarios. The payment scenario verifies the fictional account in the browser, rejects payouts before verification and for an unrelated customer, rejects insufficient funds, and checks that a successful payout reduces the company wallet while leaving turnover unchanged. Concurrent API requests with the same payout ID return the same receipt and debit the wallet once.

The simulated voucher milestone passed both Edge scenarios. The payment scenario checks all four amount cards, submits a merchant voucher purchase, and passes its code to the redemption form. It verifies that the merchant balance stays unchanged until redemption, the personal balance stays separate, and reusing a code returns HTTP 409. API checks cover personal top-up, rejection of a fractional amount, and rejection of an administrator without an eligible personal wallet.

The merchant area milestone passed both Edge scenarios. The merchant flow submits an application from the browser, verifies validation and pending status, approves the merchant as an administrator, checks company balance and turnover after customer payments, and exercises back, forward, and reload on the merchant route. It also checks that a pending merchant and an unrelated customer cannot retrieve the company overview.

The account and API milestone passed two automated Edge scenarios against a disposable PostgreSQL database. The first covers registration, email verification, password change, and recovery. The second covers merchant approval, insufficient funds, voucher redemption, concurrent confirmation of a pending payment, a peer transfer, and an administrator blocking the buyer. The production build, ESLint, and OpenAPI type generation also passed. [Browser test scenarios](frontend/e2e/crowpay.spec.ts) · [Test runner](scripts/test-e2e.ps1)

The merchant history, recipient lookup, and administration milestone passed all 30 backend tests. The integration checks cover customer and merchant history visibility, exact recipient lookup, user and merchant blocks, an administrative limit override, and audit records. The frontend build and ESLint passed. A local signed-in smoke check returned HTTP 200 for merchant history, 404 for self-lookup, and 403 for administration with the ordinary demo account.

The sent request overview reran all 29 backend tests successfully. The payment request test verified the missing and populated payment timestamps and access boundaries across merchants. The frontend build and ESLint passed. A local signed-in HTTP check returned 403 for the ordinary demo account.

The payment request milestone passed all 29 backend tests. `onlyTheNamedCustomerCanConfirmAMerchantRequestOnce` checks that an approved merchant manager can issue a request, a third party cannot create or see it, and two confirmations by the customer return one receipt and credit the merchant once.

The merchant checkout milestone passed all 28 backend tests. The checkout integration test verifies that restricted credit stays tied to its merchant, that a payment can combine matching credit and the personal wallet, and that replaying the request leaves the balances unchanged. The frontend build and ESLint passed.

The peer transfer milestone passed all 27 backend tests. The new tests cover a 5 EUR transfer and its retry, the three transfer limits, and rejection of blocked recipients and transfers with insufficient funds. A separate concurrent HTTP check returned two 200 responses and one 409, recorded one transfer, and left the sender and recipient with 0 EUR and 5 EUR respectively. [Peer transfer tests](backend/backend/src/test/java/com/example/backend/payment/PeerTransferTests.java)

The merchant voucher milestone passed all 24 backend tests. `keepsMerchantCreditsSeparateFromTheGeneralWallet` verifies that two retailer credits accumulate in a single restricted balance, a general top-up stays in the wallet, and another user sees no merchant balance. It also checks the destination ledger account and rejection of a reused code.

The voucher milestone passed all 23 backend tests. The voucher integration tests verify administrative issuance, a 25 EUR wallet credit with two journal entries, and rejection of reused, blocked, and expired codes. [Voucher tests](backend/backend/src/test/java/com/example/backend/voucher/VoucherTests.java)

The posting milestone passed all 21 backend tests. `postsOnceAndUpdatesBothWallets` checks that retrying a funding or transfer request leaves one posting, both balances are correct, and changed details cannot reuse an ID. `rollsBackAnUnfundedTransfer` checks that insufficient funds leave no persisted journal transaction. [Ledger posting tests](backend/backend/src/test/java/com/example/backend/ledger/LedgerPostingTests.java)

The ledger milestone reran all 19 backend tests successfully. Separate SQL checks created a wallet and found its automatically provisioned ledger account, accepted equal debit and credit entries, rejected unequal entries, and rejected changes to posted history.

The wallet balance run passed all 19 backend tests. `readsOnlyTheCallersWalletBalance` checked two distinct balances, the no-store header, and the rejection of an anonymous request. The React build and lint checks passed. The local demo account returned `0.00 EUR` through Vite.

The wallet milestone reran all 18 tests successfully. The registration test now checks the EUR opening balance. The merchant review test checks that pending and rejected merchants have no company wallet and approved merchants have one with a zero EUR balance. A separate PostgreSQL check applied V9 to a populated V8 schema and verified the expected two wallets.

### Startup, registration, and account security tests

| Test method | What the test does and expects |
| --- | --- |
| `contextLoads` | Starts the Spring application with the test profile. Creating the application context exercises the configured database connection, Flyway migrations, and Hibernate schema validation. |
| `savesUserAndFindsItByEachPublicIdentifier` | Saves a user, clears Hibernate’s persistence context, and reads the row back by public ID. Username and email lookup also find the account with different capitalization. The test checks the default role, generated fields, empty verification and block timestamps, and a missing username. |
| `registersAndRejectsDuplicateIdentities` | Registers a user over HTTP and expects 201 with the public ID. Reads the database to verify the Argon2id hash and the assigned USER role even when the request asks for ADMIN. A duplicate username or email with different capitalization must return 409 and `IDENTITY_ALREADY_USED`. |
| `rejectsMalformedJsonAndInvalidFields` | Sends malformed JSON, an empty object, a short password, an invalid email, and an invalid username. Every request must return 400 and `INVALID_REGISTRATION`. |
| `logsInRegisteredUsersAndEnforcesAccountBlocks` | Signs in with a case variation of the username and calls a protected endpoint with the issued bearer token. Wrong credentials, an unknown account, and a blocked account produce the same 401 response. Blocking the account also prevents further access with its previously issued token. |
| `rotatesCookiesRejectsReplayAndRevokesOnlyTheLoggedOutSession` | Signs in twice to create independent sessions. Checks the refresh cookie attributes, CSRF enforcement, rotation, replay handling, and logout as described below. |
| `returnsOnlyTheSignedInUsersCurrentProfile` | Registers two accounts and checks the exact five profile fields for each authenticated request. Verifying one email after login changes its profile immediately. Blocking that account makes its existing token return 401. Successful responses carry `Cache-Control: no-store`. |
| `requiresAValidBearerTokenForTheProfile` | Requests the profile once without credentials and once with an invalid bearer token. Both requests must return 401. |
| `changesPasswordAndRevokesExistingSessions` | Opens two sessions. Checks rejection of a missing bearer token, a wrong current password, a reused password, and a short replacement. A successful change returns 204, expires the cookie, invalidates both sessions' access and refresh tokens, and permits a fresh login with the new password. |
| `verifiesEmailOnceWithTheLatestUnexpiredAccountCode` | Requests and replaces a code, tries it from a different account, forces expiry, and confirms a fresh code once. Checks that replay fails, the owner's profile shows verification, and the other profile remains unverified. |
| `resetsVerifiedAccountUsingOnlyItsLocalMailboxCode` | Checks generic responses, local delivery for a verified email, CSRF, code replacement, expiry, password validation, single use, login with the new password, and rejection of the old password and session tokens. |

### Login limit tests

| Test method | What the test does and expects |
| --- | --- |
| `serializesParallelLoginAttemptsAndReopensThePairAfterCooldown` | Starts seven concurrent requests using case variants of one username. Expects five failures and two throttled responses. Checks Retry-After, the audit records, and successful login by another user at the same address. Moves the test account's event timestamps outside the cooldown, then signs in successfully. |
| `limitsAnAddressAcrossDistinctUnknownUsernames` | Sends thirty failures for different unknown usernames from the same IP. The following request for a new name receives 429 and a positive Retry-After. |

Test implementations are in [BackendApplicationTests](backend/backend/src/test/java/com/example/backend/BackendApplicationTests.java), [AppUserRepositoryTests](backend/backend/src/test/java/com/example/backend/user/AppUserRepositoryTests.java), and [RegistrationHttpTests](backend/backend/src/test/java/com/example/backend/auth/RegistrationHttpTests.java).

### Merchant registration tests

| Test method | What the test does and expects |
| --- | --- |
| `registersOnePendingCompanyEvenForConcurrentRequests` | Submits two applications from one account. Expects 201 and 409, one company row, and a pending company with an owner membership. A second account first receives 404, then sees the same company with its own manager role after a test membership is added. |
| `requiresAuthenticationAndRejectsAnEmptyCompanyName` | An anonymous membership lookup returns 401. An authenticated application with a blank name returns 400. |
| `onlyGlobalAdminsCanReviewPendingMerchants` (approval and rejection) | Exercises both decisions. Checks anonymous and owner access, the pending list, the status visible to the owner, the reviewer and timestamp, repeated decisions, missing merchants, and withdrawal of admin rights. |
| `concurrentDecisionsRecordExactlyOneOutcome` | Sends approval and rejection concurrently. Expects one 200, one 409, and exactly one review record consistent with the final merchant status. |

[Merchant HTTP test source](backend/backend/src/test/java/com/example/backend/merchant/MerchantHttpTests.java)

## Screenshots

### MVP acceptance in Edge

![Alex's wallet with a €75.00 personal balance and €20.00 Loop Meadow credit.](docs/screenshots/mvp-acceptance-wallet.png)

![Customer Activity with the €30.00 merchant payment expanded, the transfer, and both voucher redemptions.](docs/screenshots/mvp-acceptance-activity.png)

![Merchant requests showing the €8.00 request cancelled and the €30.00 request completed.](docs/screenshots/mvp-acceptance-requests.png)

![Loop Meadow's company wallet and history after a €30.00 payment and a €12.00 simulated payout.](docs/screenshots/mvp-acceptance-company.png)

![Admin ledger report with six matching balances and zero discrepancies.](docs/screenshots/mvp-acceptance-ledger.png)

### Merchant application review

> These screenshots show the merchant application review run from 2 December 2026. They were rendered from the Maven Surefire XML reports.

![Maven Surefire suite totals. Sixteen HTTP tests, one application startup test, and one repository test passed.](docs/screenshots/suite-summary.png)

![Individual Maven Surefire results showing all eighteen test cases, their passing status, and their recorded duration.](docs/screenshots/test-cases.png)

## How the refresh and logout test proves revocation

1. **Cookie delivery.** The HTTP client inspects the login response. The refresh cookie must carry `HttpOnly`, `Secure`, `SameSite=Strict`, and `Path=/api/v1/auth`.
2. **CSRF protection.** Refresh and logout requests that supply the refresh cookie alone must return 403. The test then obtains a CSRF cookie and sends the matching header for authorized requests.
3. **Rotation and replay.** Refreshing session A returns a different cookie and a working access token. Presenting the old cookie again returns 401. Trying the replacement cookie then also returns 401, proving that replay revoked the session.
4. **Session isolation and logout.** Session B can still refresh. Logging it out returns 204 and expires its cookie with `Max-Age=0`. Trying to refresh with the saved cookie after logout returns 401, demonstrating server-side revocation even when the client retains a copy.

These are backend HTTP checks. Browser storage behavior and simultaneous refreshes from multiple tabs would require additional tests.

## Reproduce the runs

### Automated browser scenarios

With the project JDK, PostgreSQL, Microsoft Edge, and `DB_PASSWORD` available, run the browser suite from the project root in PowerShell. Install the frontend dependencies from `frontend` with `npm.cmd ci` if needed.

```powershell
./scripts/test-e2e.ps1
```

The runner creates a disposable PostgreSQL database for the scenarios. [Browser test runner](scripts/test-e2e.ps1)

Set `CROWPAY_E2E_FRONTEND_PORT` to a free port, such as `5189`, to leave a running demo on port `5188` available.

### MVP acceptance with fresh demo fixtures

```powershell
$env:CROWPAY_E2E_FRONTEND_PORT = '5189'
./scripts/test-e2e.ps1 -MvpAcceptance
```

The runner applies the normal schema migrations in a new disposable PostgreSQL database. The scenario loads the standard demo fixture SQL, signs in to distinct Edge sessions for the customer, recipient, merchant, and administrator, and captures the application views under `docs/screenshots/`. The runner removes its temporary database when it finishes. [Acceptance scenario](frontend/e2e/mvp-acceptance.spec.ts)

### Frontend smoke check

The React production build and ESLint passed. A browser check against the local development backend signed in with a dedicated USER account, displayed its profile, reloaded the page and restored the profile, then signed out and returned to the login form. This manual check is separate from the Maven test count.

### Backend suite

Use a dedicated PostgreSQL test database. The test profile defaults to `payflow_test` on localhost. Supply the database password through `DB_PASSWORD`. If you select a different test database, set `PAYFLOW_TEST_DB_URL` to its JDBC URL. Check that any existing `SPRING_DATASOURCE_URL` override also points to the test database. [Test profile](backend/backend/src/test/resources/application-test.properties)

From the project root in PowerShell, run:

```powershell
Set-Location backend/backend
.\mvnw.cmd test
```

Maven writes suite summaries and per-test XML results to `backend/backend/target/surefire-reports/`. The screenshots document the recorded milestone run. A later run produces fresh reports and its timings may differ.

## Related documentation

- [CrowPay README](README.md)
- [Demo quickstart](docs/demo-quickstart.md)
- [OpenAPI contract](docs/openapi.yaml)
