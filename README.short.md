# CrowPay

[![Java 21](https://img.shields.io/badge/Java-21-007396?style=for-the-badge&logo=openjdk&logoColor=white)](backend/backend/pom.xml)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-1F6F43?style=for-the-badge&logo=springboot&logoColor=white)](backend/backend/pom.xml)
[![React](https://img.shields.io/badge/React-20232A?style=for-the-badge&logo=react&logoColor=61DAFB)](frontend/package.json)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-41668F?style=for-the-badge&logo=postgresql&logoColor=white)](docs/reference/configuration.md)

CrowPay is a portfolio project for simulated EUR payments. Customers, merchants, and administrators can follow transactions from the wallet through to the double-entry ledger. All funds and bank operations are simulated.

![CrowPay Everyday Payments wallet with quick actions, merchant credit and an open payment request](docs/screenshots/crowpay-preview.png)

## What you can do

- **Customer** — Redeem vouchers, manage personal and merchant credit, send money, and pay merchant requests.
- **Merchant** — Send or cancel pending payment requests, review sales, and simulate payouts.
- **Administrator** — Review merchants, manage limits and vouchers, and reconcile balances against the ledger.

## Run the demo

1. Install Java 21 or later, Node.js, and PostgreSQL. Follow the [demo quickstart](docs/demo-quickstart.md) to prepare the demo database and start the backend and frontend.
2. Open [CrowPay on localhost](http://127.0.0.1:5188/) and sign in as `demo-alex` using the [demo credentials](docs/demo-quickstart.md#accounts-and-vouchers).
3. In a fresh demo, the wallet shows €75 in personal funds, €25 in Loop Meadow credit, and a pending €30 payment request.

[Documentation](docs/crowpay.md) · [API reference](docs/reference/api.md) · [Tests and MVP screenshots](test.md) · [Full README](README.md) · [MIT License](LICENSE)
