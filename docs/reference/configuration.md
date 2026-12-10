# Configuration reference

<!-- Owner: CrowPay project maintainer | Last verified: 2026-12-08 -->

Set environment variables in the shell or IDE configuration before starting the relevant process.

| Setting | Default or example | Purpose |
| --- | --- | --- |
| `DB_PASSWORD` | Required for local PostgreSQL | Database password used by the backend and the PowerShell scripts. |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5432/payflow` | Overrides the backend JDBC URL. The demo profile defaults to `crowpay_demo`. |
| `SPRING_DATASOURCE_USERNAME` | `postgres` | Overrides the backend database user. The demo and browser test scripts use the local PostgreSQL `postgres` user. |
| `SERVER_PORT` | `8082` in development, `8083` in the demo | Sets the backend port. Update the frontend proxy target to match when changing it. |
| `CROWPAY_API_PORT` | `8082` | Sets Vite's API proxy target. Use `8083` for the demo. |
| `SPRING_PROFILES_ACTIVE` | `local-mail` for simulated email, `demo` for demo fixtures | Selects a Spring profile. |
| `CROWPAY_PG_BIN` | `C:/Program Files/PostgreSQL/19/bin` | Overrides the PostgreSQL tools directory used by the scripts. |

[Backend configuration](../../backend/backend/src/main/resources/application.properties) · [Vite configuration](../../frontend/vite.config.ts)
