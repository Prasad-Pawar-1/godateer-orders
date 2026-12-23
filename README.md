# Godateer Orders

Godateer Orders is a planned mobile-first ordering and inventory management application for a mushroom farming business. Customers will use it to place orders, and the business will use it to manage orders and track stock.

## Project status

The Angular frontend and Spring Boot backend are scaffolded. The frontend displays the backend health status during local development.

## Planned technology stack

| Area | Technology |
| --- | --- |
| Frontend | Angular 21 with TypeScript, RxJS and Angular Signals |
| JavaScript runtime | Node.js 22.23.5 |
| Backend | Java 21 and Spring Boot 4.0.10 |
| Spring Framework | Version managed by Spring Boot |
| Backend build | Maven Wrapper |
| Database | PostgreSQL 17 |
| API | REST with JSON |
| Version control | Git |
| Containerization | Docker when required |

## Intended monorepo structure

The frontend and backend will build independently.

- `frontend/` contains the Angular application.
- `backend/` contains the Spring Boot application.
- `docs/` contains requirements, architecture and design documentation.

## Run the application locally

Install Java 21, Node.js 22.23.5 with npm, and PostgreSQL 17. Start PostgreSQL on `localhost:5432` and make sure the database `godateer_orders` exists and the role `godateer_app` can connect to it.

### Start Spring Boot

From the repository root, run these commands in PowerShell. Enter the password for `godateer_app` when prompted.

```powershell
Set-Location backend
$databasePassword = Read-Host 'Local PostgreSQL password' -AsSecureString
$env:DB_PASSWORD = [System.Net.NetworkCredential]::new('', $databasePassword).Password
$env:SPRING_PROFILES_ACTIVE = 'dev'
$signingKeyBytes = New-Object byte[] 32
$random = [System.Security.Cryptography.RandomNumberGenerator]::Create()
try {
    $random.GetBytes($signingKeyBytes)
    $env:APP_AUTH_JWT_SIGNING_KEY = [Convert]::ToBase64String($signingKeyBytes)
} finally {
    $random.Dispose()
    [Array]::Clear($signingKeyBytes, 0, $signingKeyBytes.Length)
}
.\mvnw.cmd spring-boot:run
```

The backend listens on `http://localhost:8080`. The environment variables apply to the current PowerShell session and its child processes.

### Start Angular

In a second PowerShell terminal, run these commands from the repository root.

```powershell
Set-Location frontend
npm.cmd ci
npm.cmd start
```

Open `http://localhost:4200`. The Angular development server forwards `/actuator/health` to Spring Boot on port 8080. With a healthy backend, the page displays `Backend health: UP`.

### Backend environment variables

| Variable | Local development | Production |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | `dev` | `prod` |
| `DB_PASSWORD` | Required | Required |
| `DB_URL` | Set by the `dev` profile | Required PostgreSQL JDBC URL |
| `DB_USERNAME` | Set by the `dev` profile | Required PostgreSQL role |
| `APP_AUTH_JWT_SIGNING_KEY` | Required Base64-encoded random key of at least 32 bytes | Required, supplied by the deployment secret store |
| `APP_AUTH_JWT_ISSUER` | Defaults to `godateer-orders` | Set to the issuer expected by this deployment |
| `APP_AUTH_JWT_AUDIENCE` | Defaults to `godateer-orders-api` | Set to the audience expected by this deployment |

Supply passwords through the process environment. Liquibase manages the PostgreSQL schema at backend startup.

The PowerShell example generates a new local key each time. Previously issued tokens become invalid when the key changes. Keep the key out of files committed to Git.

Verified, enabled accounts can send `email` and `password` to `POST /api/auth/login` and receive an `accessToken` valid for 15 minutes. Send it as `Authorization: Bearer <accessToken>` to `GET /api/auth/me` to read the account's ID, name, email, and role. Public registration always creates a `CUSTOMER`. Changing a role or enabled status invalidates access and refresh credentials issued before that change.

### Refresh sessions and CSRF

1. Send `GET /api/auth/csrf` on the same origin as the app. Spring Security sets a JavaScript-readable `XSRF-TOKEN` cookie on `/`.
2. For each `POST /api/auth/login`, `POST /api/auth/refresh`, and `POST /api/auth/logout`, include the cookie and send its exact value in the `X-XSRF-TOKEN` header. Same-origin Angular requests made with relative URLs use these default names. A test client can retain cookies in its cookie jar and copy the CSRF cookie value into the header. Missing or incorrect proof returns `403`.
3. Login and refresh return the access JWT in `accessToken` and set an HttpOnly `godateer_refresh` cookie. Refresh accepts an empty body, replaces the cookie, and preserves the original session expiry. A replay revokes the session family and returns `401`.
4. Logout accepts an empty body, revokes the family if present, and expires the refresh cookie. It returns `204` even when the cookie is absent or the family was already revoked. Previously issued access JWTs remain valid until their own expiration.

Both cookies use `SameSite=Lax`. The refresh cookie is scoped to `/api/auth`. HTTPS is required for the cookies by default, including in `prod`. The `dev` profile disables the Secure flag for local HTTP. Set `APP_AUTH_REFRESH_LIFETIME` to an ISO-8601 duration to override the default `P7D` (seven days). Changes to this setting apply to new sessions.

For local development, open Angular at `http://localhost:4200` while Spring Boot runs on port 8080. The Angular dev server forwards relative `/api/**` requests to Spring Boot.

- **Sign in.** Open `/login` and enter your verified account credentials. Angular fetches `/api/auth/csrf` before the first auth POST and sends `X-XSRF-TOKEN` on login, refresh, and logout. On successful login, Angular keeps the access token in memory and opens `/account`.
- **Resend verification.** Follow **Resend verification email** from sign-in or the signup confirmation. The page sends the signup email to `POST /api/auth/resend-verification`. Every syntactically valid request gets the same `202`. Wait five minutes from the last issued link before requesting another, then check Mailpit or your inbox. Previous links remain usable until they expire or any link successfully verifies the account. Verification still requires the original signup password.
- **Reload.** When `/account` needs to restore a session, it waits for `/api/auth/refresh` to exchange the browser's HttpOnly refresh cookie for a new access token before loading the profile. Within a tab, concurrent protected requests share one refresh. On browsers with Web Locks, tabs on the same origin serialize login, refresh and logout before the browser sends the cookie. Where Web Locks are unavailable, each tab still shares a single refresh internally. Simultaneous refreshes in different tabs can trigger replay protection, requiring sign-in again. A browser lock error can be retried without an unlocked request. A refresh `401` returns the user to `/login`.
- **Sign out.** Select **Sign out** on `/account`. After the server confirms logout, Angular clears the in-memory session and opens `/login`. If you navigate within the app during sign-out, the request can still finish. If logout fails while the account page remains open, it shows an error and lets you retry.

The resend cooldown is enforced in PostgreSQL across backend instances. Each process also limits resend admission to 60 per minute and eight outstanding jobs. For a multi-instance public deployment, apply ingress rate limiting to the resend endpoint.

### Initialize a fresh database

Create an empty PostgreSQL database with a `public` schema and give the configured database role permission to create tables there. Start the backend using the appropriate Spring profile. Liquibase applies the account, verification, refresh-session and verification-resend changesets through `backend/src/main/resources/db/changelog/db.changelog-master.xml`.

### Provision the first SUPER_ADMIN

Use an authorized operator terminal and a staff email separate from any customer account. Before running the command, confirm the business owner controls that mailbox through a trusted out-of-band check. Typing `YES` attests to that check and records the email as verified. The command prompts for a 15–128-character password twice without echoing it.

In an interactive Windows PowerShell terminal, enter the backend directory and run the usual database and JWT environment setup from **Start Spring Boot**. Stop before the `spring-boot:run` line. Ensure that profile points to the intended database and then run:

```powershell
.\mvnw.cmd package -DskipTests
if ($LASTEXITCODE -ne 0) { throw 'Backend build failed' }
java.exe -jar .\target\godateer-orders-0.0.1-SNAPSHOT.jar --spring.profiles.active=dev,provision-super-admin --spring.main.web-application-type=none
```

For production use the `prod,provision-super-admin` profiles and the deployment environment settings. Invoke the JAR directly from a real terminal for password input. After success the command exits. A matching email or an existing `SUPER_ADMIN` causes it to stop without promoting or replacing an account. Sign in through the normal flow and confirm `GET /api/auth/me` reports `SUPER_ADMIN`. Start the web application without the provisioning profile.

### Upgrade a database managed by Flyway

1. Back up the database and stop the old backend and any Flyway migration jobs. Keep the existing `public.flyway_schema_history` and the application tables.
2. Start the new backend against that database using the existing profile settings. Liquibase verifies the successful V1 and V2 Flyway history and checks the tables, columns, identity sequence, and constraints before recording the schema changesets.
3. Check startup and confirm the two adoption entries. The tables and their data remain in place.

```sql
SELECT id, exectype
FROM public.databasechangelog
WHERE id IN ('create-customer-accounts', 'create-email-verification-tokens')
ORDER BY orderexecuted;
```

Both entries should be `MARK_RAN`. If validation reports `Liquibase baseline refused`, resolve the indicated discrepancy before restarting. For a database at V1 only, apply V2 using the previous Flyway-based release before attempting the transition again. The original V1 and V2 scripts remain in `backend/src/main/resources/db/migration`.

### Registration email wiring

`POST /api/auth/register` accepts `name`, `email`, and `password`. Valid new and duplicate registrations both return the same generic `202`. The link opens `/verify-email.html`, where the user can submit their signup password. The page posts the password and token to `POST /api/auth/verify-email`. Successful verification returns `204`. The token expires after 30 minutes.

The backend schedules SMTP delivery after the database commit. Delivery failures leave the account unverified and are logged without the link or recipient. Delivery tasks run in memory. If delivery fails, customers can request a resend after the cooldown.

#### Local inbox with Mailpit

Run Mailpit before starting the backend with the `dev` profile. With Docker, run this in a separate terminal.

```powershell
docker run --rm --name godateer-mailpit -p 127.0.0.1:1025:1025 -p 127.0.0.1:8025:8025 axllent/mailpit
```

The backend sends mail to `localhost:1025` without SMTP credentials in the `dev` profile. Register a test account through the API, open the message at `http://localhost:8025`, and follow the link. Enter the signup password and select **Verify email** to complete verification. See the [Mailpit Docker documentation](https://mailpit.axllent.org/docs/install/docker/).

#### Production SMTP

Set `SMTP_HOST`, `SMTP_PORT`, `SMTP_USERNAME`, `SMTP_PASSWORD`, and `SMTP_FROM` in the deployment environment. The `prod` profile requires authenticated SMTP with STARTTLS and server hostname verification. Use your provider's STARTTLS submission port and an authorized sender address.

Set `APP_AUTH_CONFIRMATION_PAGE` to the public HTTPS URL of the confirmation page for deployed environments. Serve the page and `/api/auth/verify-email` on the same origin. The default is `http://localhost:8080/verify-email.html`.

### Load the local catalogue fixture

The catalogue is empty on a fresh database. After starting the backend once to apply Liquibase, run this from the repository root against your local development database. PostgreSQL prompts for the role password.

```powershell
& 'C:\Program Files\PostgreSQL\17\bin\psql.exe' -h localhost -p 5432 -U godateer_app -d godateer_orders -W -v ON_ERROR_STOP=1 -f backend/fixtures/local-catalogue.sql
```

The fixture adds or updates these **local trial prices**. Rerunning it updates rows by slug and preserves their IDs. Reload the storefront or call `GET /api/products` to see the products. Production migrations create the catalogue schema without seed data.

| SKU | Product | Pack weight | Trial price |
| --- | --- | --- | --- |
| `GOD-OYS-FRESH-200` | Fresh Oyster Mushrooms | 200 g | ₹59 |
| `GOD-OYS-DRIED-050` | Dried Oyster Mushrooms | 50 g | ₹139 |
| `GOD-OYS-POWDER-050` | Oyster Mushroom Powder | 50 g | ₹149 |

### Run backend tests

From `backend`, run `.\mvnw.cmd test` to run the registration unit tests. Provide two empty disposable databases to also test fresh setup and migration from Flyway:

- `REGISTRATION_TEST_DB_URL` must use `jdbc:postgresql://127.0.0.1:<port>/godateer_registration_test_<32 lowercase hex characters>`.
- `REGISTRATION_TEST_DB_USER` is the role authorized to migrate and write to that disposable database.
- `REGISTRATION_TEST_DB_PASSWORD` supplies its password when the disposable server requires one.
- `MIGRATION_TEST_DB_URL` must use `jdbc:postgresql://127.0.0.1:<port>/godateer_migration_test_<32 lowercase hex characters>`. It uses the same test credentials and is seeded with Flyway before Liquibase runs.

Run the same Maven command with those variables set. The upgrade test checks refusal of partial and drifted schemas, verifies preservation of an account and token, and checks that a subsequent Liquibase run leaves the baseline in place. Discard both test databases after the run.
