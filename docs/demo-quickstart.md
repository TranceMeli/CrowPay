# CrowPay demo quickstart

The demo uses a dedicated local PostgreSQL database named `crowpay_demo`. It includes five verified accounts, wallet balances, a pending merchant review, a pending payment request, and two single-use vouchers. All funds are simulated.

## Start the demo

Use PowerShell with the project JDK, npm, and local PostgreSQL available. Set `DB_PASSWORD` in the shell that runs the backend. The local PostgreSQL `postgres` user needs permission to create a database. Set `CROWPAY_PG_BIN` if PostgreSQL is installed outside `C:/Program Files/PostgreSQL/19/bin`.

From the project root, prepare the database and start the backend on port 8083. Flyway initializes the fixtures on the first startup.

```powershell
./scripts/demo.ps1
Set-Location backend/backend
./mvnw.cmd "-Dspring-boot.run.profiles=demo" spring-boot:run
```

In a second shell, start Vite from the project root. Run `npm.cmd ci` in `frontend` first if its dependencies are missing.

```powershell
Set-Location frontend
$env:CROWPAY_API_PORT = '8083'
npm.cmd run dev -- --mode demo --host 127.0.0.1 --port 5188
```

Open [CrowPay Demo](http://127.0.0.1:5188). Use the numeric address to keep the demo sign-in cookies separate from the development app at `localhost:5178`.

## Accounts and vouchers

All five accounts use the password `CrowPayDemo!2026`.

| Username | Starting state |
| --- | --- |
| `demo-alex` | Customer with €75 personal balance, €25 Loop Meadow credit, and a pending €30 request from Loop Meadow |
| `demo-sam` | Transfer recipient with €20 personal balance |
| `demo-loop` | Owner of approved merchant Loop Meadow |
| `demo-story` | Owner of Story Lantern, whose application is pending |
| `demo-admin` | Platform administrator who can review Story Lantern |

| Voucher code | Credits |
| --- | --- |
| `CrowPayDemo-TopUp-00000000000001` | €10 personal balance |
| `CrowPayDemo-LoopM-00000000000001` | €25 Loop Meadow credit |

Each voucher can be redeemed once per reset and expires 30 days after the demo data is initialized.

Sign in as Alex and confirm the pending €30 request before redeeming the Loop Meadow voucher. The receipt shows €25 from Loop Meadow credit and €5 from the personal wallet, leaving €70 in the personal wallet. Search for `demo-sam` to demonstrate a transfer. Sign in as `demo-loop` to see the merchant side of the request, or as `demo-admin` to review Story Lantern.

## Reset the demo

Stop the demo backend with Ctrl+C. From the project root, run `./scripts/demo.ps1 -Reset` and start the demo backend again. Sign in again after reset. Reset removes all demo activity and restores the starting accounts, balances, request, and vouchers on the next backend startup. The script checks the exact database name and its ownership marker. PostgreSQL rejects the reset while a client is connected. Running the script without `-Reset` preserves an existing demo.
