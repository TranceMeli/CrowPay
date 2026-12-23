# CrowPay documentation

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-10 -->

CrowPay is a local learning project for customers, merchants, and administrators exploring simulated EUR payments. It covers wallets, vouchers, transfers, merchant checkout, payouts, and traceable ledger entries.

| Section | Use it to | Pages |
| --- | --- | --- |
| Tutorials | Learn by completing a payment and a payout | [First payment and payout](tutorials/first-payment-and-payout.md) |
| How-to guides | Start the application or complete a customer, merchant, or admin task | [Set up the demo](demo-quickstart.md) · [Run locally and troubleshoot](how-to/run-locally.md) · [Use CrowPay](how-to/operate-crowpay.md) |
| Reference | Look up requests, responses, and settings | [API reference and errors](reference/api.md) · [Endpoint examples](reference/api-examples.md) · [OpenAPI contract](openapi.yaml) · [Configuration](reference/configuration.md) |
| Explanation | Understand why balances, bookings, and permissions work as they do | [Wallets, ledger, and security](explanation/architecture.md) · [Mermaid diagrams](explanation/diagrams.md) |

## Demo walkthrough

The [guided demo](tutorials/first-payment-and-payout.md) includes screenshots of payment review and payout. The [MVP acceptance screenshots](../test.md#mvp-acceptance-in-edge) show the wallet, customer Activity, request statuses, company history, and ledger reconciliation. The [acceptance results](../test.md#mvp-acceptance-results) record the balances and checks from that run.

## Common tasks

[Use CrowPay](how-to/operate-crowpay.md) to find steps for vouchers, transfers, merchant applications, payment requests, payouts, and admin reviews.

## Privacy

The [privacy section](explanation/architecture.md#privacy) describes the profile download, cookies, and requirements for a public deployment.

## MVP customer banking

### Simulated customer bank account

A customer can connect one fictional personal bank account and verify it using a test code. The customer uses only the supplied demo bank details. Verification unlocks two actions in the personal wallet.

| Action | Expected result |
| --- | --- |
| Simulate a deposit | Increase the personal wallet balance by the confirmed EUR amount. |
| Simulate a withdrawal | Reduce the personal wallet balance by the confirmed EUR amount and show the fictional account as the destination. |

Both actions update the ledger and balance in the same transaction. The account must be verified, a withdrawal requires sufficient personal funds, and retrying an already booked operation returns its original receipt. The customer can find both operations under **Wallet → Simulated personal bank account → Personal bank transaction history**. See the [customer bank instructions](how-to/operate-crowpay.md#use-the-simulated-personal-bank-account).

## Project resources

- [Contribution and documentation maintenance guide](../CONTRIBUTING.md)
- [Changelog](../CHANGELOG.md) and [development history](../README.full.md#how-the-project-took-shape)
- [Test results and reproduction steps](../test.md)
- [Interactive design mockups](mockups/crowpay-experience.html)
- [MIT License](../LICENSE)
