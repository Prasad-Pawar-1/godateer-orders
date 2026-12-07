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

Supply passwords through the process environment. To run the Spring Boot tests against local PostgreSQL, keep `SPRING_PROFILES_ACTIVE=dev` and `DB_PASSWORD` set and run `.\mvnw.cmd test` from `backend`.
