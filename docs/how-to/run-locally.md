# Run CrowPay locally

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

Start the development frontend and API on Windows. Use the [demo quickstart](../demo-quickstart.md) for seeded demo data.

## Prerequisites

| Requirement | Project setup |
| --- | --- |
| Operating system | Windows with PowerShell for the commands and scripts in this guide. |
| Java | JDK 21 or later with `JAVA_HOME` configured. Maven is available through the project wrapper. |
| Node.js and npm | Use Node.js 24 with npm for the frontend and linting commands in this guide. |
| PostgreSQL | Local server on port 5432. The Windows scripts default to the PostgreSQL 19 tool directory. |
| Browser | Microsoft Edge is used for the automated browser scenarios. |

## Start and build CrowPay

### Local development

Start PostgreSQL and create the `payflow` database. Set `DB_PASSWORD` in the backend shell. From the project root, start the backend.

```powershell
Set-Location backend/backend
./mvnw.cmd spring-boot:run
```

Open a second PowerShell window at the project root and start the frontend.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

Open [CrowPay](http://localhost:5178). Vite forwards API calls to the backend on port 8082. Check the backend independently with `Invoke-RestMethod http://localhost:8082/actuator/health`.

### Build artifacts

Run `./mvnw.cmd package` from `backend/backend` to build the Spring Boot JAR. That command runs the backend tests and requires the [test database setup](../../test.md#backend-suite). Run `npm.cmd run build` from `frontend` to build the frontend in `frontend/dist`. A production deployment and Docker Compose setup are future work.

## Troubleshooting

| Symptom | What to check |
| --- | --- |
| Backend cannot connect to PostgreSQL | Start PostgreSQL, confirm the database exists, and check the JDBC URL, username, and `DB_PASSWORD`. |
| Frontend starts but API requests fail | Check the backend health endpoint and confirm `CROWPAY_API_PORT` matches the backend port. |
| API returns HTTP 401 | Sign in again or obtain a fresh access token. A backend restart invalidates tokens signed with the previous startup key. |
| An address is already in use | Check port 5178 or 8082 for development, or 5188 or 8083 for the demo. Stop the process using the intended port before retrying. |
| Demo reset fails while the database is in use | Stop the demo backend and disconnect any database clients from `crowpay_demo`, then retry. |
| A verification or recovery code is unavailable | Enable the `local-mail` profile for local simulation. Recovery messages are written to the [local mailbox](../../README.full.md#10-recover-a-password-through-the-simulated-mailbox). |

Inspect the terminal output of the Spring Boot and Vite processes for startup errors.
