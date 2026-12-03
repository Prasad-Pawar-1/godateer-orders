# Godateer Orders

Godateer Orders is a planned mobile-first ordering and inventory management application for a mushroom farming business. Customers will use it to place orders, and the business will use it to manage orders and track stock.

## Project status

Initial setup. The frontend and backend have yet to be scaffolded.

## Planned technology stack

| Area | Technology |
| --- | --- |
| Frontend | Angular 21 with TypeScript, RxJS and Angular Signals |
| JavaScript runtime | Node.js 22.23.5 |
| Backend | Java 21 and Spring Boot 4.0.8 |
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
