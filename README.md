# CrowPay

[![CrowPay tests](https://github.com/TranceMeli/CrowPay/actions/workflows/tests.yml/badge.svg?branch=main)](https://github.com/TranceMeli/CrowPay/actions/workflows/tests.yml) · **[Live test dashboard](https://trancemeli.github.io/CrowPay/)**

[![Java 21](https://img.shields.io/badge/Java-21-007396?style=for-the-badge&logo=openjdk&logoColor=white)](backend/backend/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-1F6F43?style=for-the-badge&logo=springboot&logoColor=white)](backend/backend/pom.xml)
[![React](https://img.shields.io/badge/React-20232A?style=for-the-badge&logo=react&logoColor=61DAFB)](frontend/package.json)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-41668F?style=for-the-badge&logo=postgresql&logoColor=white)](docs/reference/configuration.md)

CrowPay simulates EUR payments from a customer's wallet to a merchant's payout. All funds and bank operations are fictional.

**[Read the full README →](README.full.md)** · [Run the demo](docs/demo-quickstart.md) · [Test results](test.md) · [MIT License](LICENSE)

![CrowPay Everyday Payments wallet with quick actions, merchant credit and an open payment request](docs/screenshots/crowpay-preview.png)

## Explore the demo

- **Customers** send money, redeem vouchers and pay merchant requests.
- **Merchants** request payments, review sales and simulate payouts.
- **Administrators** review merchants and reconcile balances against the double-entry ledger.

Try the [first payment tutorial](docs/tutorials/first-payment-and-payout.md) to see how €25 in merchant credit and €5 from the personal wallet cover a €30 request.

## Development history

Ten [financial integrity checks](test.md#financial-integrity) guard against duplicate bookings, overdrafts and ledger drift. All ten passed against an isolated PostgreSQL database. The dashboard blocks release if any required result is missing or unreliable. [Full development history](README.full.md#how-the-project-took-shape)
