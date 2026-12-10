# CrowPay architecture diagrams

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-10 -->

## Runtime components

```mermaid
flowchart LR
    Browser["Browser / React"]
    Vite["Vite dev server"]
    API["Spring Boot REST API"]
    Security["Spring Security"]
    Services["Wallet, merchant, and payment services"]
    Ledger["Ledger posting service"]
    Flyway["Flyway migrations"]
    DB[("PostgreSQL")]

    Browser -->|"Local HTTP and API calls"| Vite
    Vite -->|"Proxy /api"| API
    API --> Security --> Services
    Services --> Ledger
    Services --> DB
    Ledger -->|"Entries and balance updates"| DB
    Flyway -->|"Manage schema"| DB
```

## Wallet and ledger class model

The diagram focuses on ownership and funded payments. A wallet belongs to one user or one merchant. A ledger account represents a wallet, merchant credit, or a system account. Each posting has an equal debit and credit.

```mermaid
classDiagram
    class User
    class Merchant
    class MerchantMembership
    class Wallet {
        +Decimal balance
    }
    class MerchantCredit {
        +Decimal balance
    }
    class LedgerAccount
    class LedgerTransaction
    class LedgerEntry {
        +String side
        +Decimal amount
    }
    class MerchantPayment {
        +Decimal amount
        +Decimal restrictedAmount
    }

    User "1" -- "0..1" MerchantMembership : holds
    Merchant "1" -- "0..*" MerchantMembership : has
    User "0..1" -- "0..1" Wallet : personal owner
    Merchant "0..1" -- "0..1" Wallet : company owner
    User "1" -- "0..*" MerchantCredit : holds
    Merchant "1" -- "0..*" MerchantCredit : accepts
    Wallet "0..1" -- "1" LedgerAccount : booked through
    MerchantCredit "0..1" -- "1" LedgerAccount : booked through
    LedgerTransaction "1" *-- "2" LedgerEntry : contains
    LedgerAccount "1" -- "0..*" LedgerEntry : receives
    MerchantPayment "0..1" -- "1..2" LedgerTransaction : funding postings
```

## Confirm a merchant payment request

The funding split uses matching merchant credit first. In the demo, the €30 request combines €25 of Loop Meadow credit and €5 from the personal wallet.

```mermaid
sequenceDiagram
    actor Customer
    participant UI as React app
    participant API as Spring Boot API
    participant Ledger as Ledger
    participant DB as PostgreSQL

    Customer->>UI: Confirm the payment request
    UI->>API: POST request confirmation
    API->>DB: Check caller and lock request
    alt Request already paid
        DB-->>API: Existing payment
        API-->>UI: Original receipt
    else Request cancelled
        API-->>UI: HTTP 409 REQUEST_CANCELLED
    else Request pending
        API->>DB: Check merchant, limits, and balances
        API->>Ledger: Book personal remainder and matching credit
        Ledger->>DB: Write balanced entries and update wallets
        API->>DB: Record payment, link request, and commit
        API-->>UI: Receipt with actual funding split
    end
    UI-->>Customer: Show receipt
```

Failed validation or booking rolls back the transaction. Confirmation and cancellation acquire the same row lock. After the first operation commits, the second operation sees the resulting state. A database constraint also enforces that a request can hold either a payment reference or a cancellation timestamp.

```mermaid
stateDiagram-v2
    [*] --> PENDING
    PENDING --> COMPLETED: Customer payment commits
    PENDING --> CANCELLED: Merchant cancellation commits
    COMPLETED --> [*]
    CANCELLED --> [*]
```

## Verify the demo account and pay out

```mermaid
sequenceDiagram
    actor Owner as Merchant owner
    participant UI as React app
    participant API as Spring Boot API
    participant Ledger as Ledger
    participant DB as PostgreSQL

    Owner->>UI: Enter details from the demo card
    UI->>API: Request a verification code
    API->>DB: Save code hash and expiry
    API-->>UI: Return demo code
    Owner->>UI: Enter demo code
    UI->>API: Confirm account
    API->>DB: Verify code and mark account verified
    Owner->>UI: Confirm amount
    UI->>API: POST payout with request ID
    API->>DB: Check owner, account verification, and request ID
    alt Same request ID and amount already booked
        DB-->>API: Existing payout
    else New payout with sufficient funds
        API->>Ledger: Debit company wallet and credit simulated settlement
        Ledger->>DB: Write balanced entries and reduce wallet balance
        API->>DB: Save payout and commit
    end
    API-->>UI: Receipt with ledger reference
```

The [demo tutorial](../tutorials/first-payment-and-payout.md) shows these transactions in the app. The [OpenAPI contract](../openapi.yaml) supplies exact API paths and status codes.
