# Changelog

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-10 -->

This file records user-visible and developer-facing changes. The [development history](README.full.md#how-the-project-took-shape) records the implementation milestones and verification.

## [Unreleased]

### Added

- Fictional personal bank account verification, simulated wallet deposits and withdrawals, and a customer bank transaction history.
- Unified customer Activity with filters and transaction details.
- Payment request statuses and merchant cancellation for pending requests.
- A reproducible MVP acceptance run with fresh demo fixtures and screenshots.
- Personal and company wallets, merchant-specific credit, voucher purchases and redemption, personal transfers, merchant checkout, and payment requests.
- Merchant applications, approval, company wallet and turnover views, simulated account verification, payouts, and filterable company transaction history.
- Administration for merchant reviews, account and merchant blocks, vouchers, payment limits, and audit records.
- An isolated demo with sample accounts, voucher codes, and a repeatable reset.
- A guided payment-to-payout tutorial with application screenshots, task guides, reference pages, and an architecture explanation.

### Changed

- Wallet, voucher, payment review, and payout screens now share a consistent layout and display the funding breakdown before confirmation.
- The root README links to focused documentation pages, contribution instructions, and this changelog.
- The documentation index links to the API error reference, the MVP acceptance evidence, and the payment request state diagram.

### Security

- Short-lived access tokens, rotating HttpOnly refresh cookies, CSRF protection, Argon2id password hashing, and login rate limits protect account access.
- The API scopes wallets, payouts, and payment history to authorized accounts and merchant memberships.
