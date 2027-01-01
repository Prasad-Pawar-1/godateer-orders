# Godateer Orders

## Project Objective

Build a production-style, mobile-first ordering and inventory
management application for a mushroom farming business.

The application should be maintainable, secure, testable and
suitable for real customers.

## Technology Stack

- Frontend: Angular 21, TypeScript, RxJS, Signals
- Node.js: 22.23.5
- Backend: Java 21, Spring Boot 4.0.10
- Spring Framework: Managed by Spring Boot
- Build tool: Maven Wrapper
- Database: PostgreSQL 17
- API: REST with JSON
- Version control: Git
- Containerization: Docker when required

## Repository Structure

Use a monorepo with independently buildable applications.

- frontend/ — Angular application
- backend/ — Spring Boot application
- docs/ — Requirements, architecture and design documentation

## Architecture Principles

- Use a modular monolithic backend.
- Follow separation of concerns and SOLID principles.
- Keep implementation simple and maintainable.
- Prefer existing framework capabilities.
- Discuss major architectural decisions before implementation.
- Build features incrementally.

## Frontend Standards

- Prefer standalone Angular components.
- Enable strict TypeScript checking.
- Use Signals and RxJS where appropriate.
- Use reusable components and services.
- Provide loading, error and empty states.
- Follow responsive design and accessibility practices.
- Include UI/UX in the definition of done for every feature. Reuse the Godateer design system for typography, colours, spacing and interactive controls.
- Keep navigation and actions discoverable on mobile and desktop. Verify keyboard access, visible focus and usable layouts for long forms, lists and dialogs.
- Mark required fields and show specific, accessible field errors after interaction or submission. Focus and scroll to the first invalid field, and map server validation to controls when the response identifies a field.
- Provide meaningful loading, empty, success and error feedback as part of the feature.
- Identify affected items or fields in errors and give users a direct action to resolve them. Keep action eligibility consistent across related screens, including while validation or submission is pending.
- Reuse shared design tokens, navigation and form components. Verify representative mobile, tablet and desktop layouts, keyboard access, visible focus, contrast and reduced-motion behavior. Target WCAG 2.2 AA and state the scope and limits of accessibility verification.
- Review information architecture and visual hierarchy across each affected workflow. Remove navigation or actions that duplicate a primary path without adding context. Keep responsive layouts and action placement consistent, and visually inspect complete pages at representative widths for significant UI changes.
- Keep role-authorized global navigation visible across routes and indicate the active section separately from permissions. Close mobile disclosures on link selection and Escape, and return focus to the toggle on Escape.
- Reuse panel spacing, borders and action groups across customer and staff pages. Align and stretch comparable cards within each grid row, let independent sections size to their content, and align monetary labels and values in checkout and order summaries.

## Backend Standards

- Use constructor-based dependency injection.
- Separate controller, service and persistence responsibilities.
- Use DTOs for API request and response contracts.
- Apply input validation and consistent exception handling.
- Define appropriate transaction boundaries.
- Use database constraints and versioned schema migrations.

## Security Standards

- Keep passwords, credentials and secrets out of source control.
- Validate and authorize requests on the backend.
- Use least-privilege access.
- Preserve existing security controls.
- Avoid logging sensitive customer information.

## Observability

- Include request traceability, meaningful business and security events, and safe exception handling in every feature's definition of done.
- Use parameterized logs with correlation IDs and sanitized route templates. Keep credentials, tokens, request and response bodies, and personal data out of logs.
- Preserve one sanitized stack trace for an unexpected failure. Use concise feedback for expected validation and authorization failures.
- Consider CPU, memory, database and storage costs. Reuse configured logs, metrics and database audit history, and bound file retention and asynchronous work.
- Prefer the existing framework and keep observability proportionate to the feature.

## Testing and Verification

- Verify the authentication lifecycle whenever routing, authentication or authenticated API initialization changes. Check that sessions survive reloads on both public and protected routes, and that dependent requests wait for restoration.
- Add focused regression coverage for authentication defects. Distinguish session restoration, rejected sessions and temporary failures in the UI, and avoid duplicate or unnecessary authentication requests.

- Test critical business logic and failure scenarios.
- Add appropriate unit and integration tests.
- Verify builds and relevant tests after implementation.
- Report actual verification results and unresolved issues.

## Development Environment

The local development environment uses Windows, PowerShell
and VS Code.

NVM 2 manages Node.js 22.23.5.

If the Codex sandbox cannot resolve the active Node.js version,
locate the installed runtime and temporarily prepend its
directory to PATH for the current PowerShell process.

Keep the sandbox enabled and preserve system configuration.

## Development Workflow

1. Understand requirements and acceptance criteria.
2. Discuss implementation approaches and trade-offs.
3. Allow the developer to propose a solution.
4. Implement the agreed approach.
5. Review correctness, maintainability and security.
6. Run relevant builds and tests.
7. Explain important design decisions and technical concepts.
8. Update relevant documentation.

### Feature branches and pull requests

- Fetch `origin` and synchronize local `main` with `origin/main` before starting a new feature. Create a feature branch before implementation.
- Preserve unrelated local changes. Keep credentials, tokens, and local configuration out of Git.
- Follow the requirements and agreed acceptance criteria. Use Liquibase for every database schema change.
- Add appropriate tests for new functionality. Run relevant automated tests and `git diff --check` before committing. Check the staged diff with `git diff --cached --check`.
- Create focused commits and concise pull request descriptions. Document meaningful implementation decisions and manual testing instructions.
- Push only feature branches. Address review findings on the same feature branch.
- Require human code review and successful CI before merging. Never automatically merge a pull request.

### Token and Resource Efficiency

- Inspect only files relevant to the current task. Avoid repeated repository-wide analysis and unnecessary refactoring.
- Reuse existing implementations, workspaces, dependencies, build tools, caches and development infrastructure.
- Run targeted tests for changed functionality and regression risks. Do not repeat successful tests against unchanged code.
- Rely on GitHub PR CI for full test suites and production builds unless additional local verification is explicitly justified. Start full-stack browser environments only when necessary.
- Prefer the D drive for temporary files, caches, generated artifacts and test infrastructure. Inspect existing npm and Maven caches before relocating them. Avoid unnecessary C-drive storage growth, installations and worktrees.
- Clean up disposable infrastructure after use. Preserve existing databases, security controls, local user files, shared dependencies and unrelated changes.
- Keep output concise and focus on changes, test results, risks and next actions.

## Learning Objectives

The project owner is an Angular developer transitioning
towards full stack engineering.

When introducing a new engineering concept, explain its
purpose, practical application and relevant trade-offs before
using it.

Encourage independent problem-solving and ensure the developer
can explain significant implementation decisions in interviews.

Keep changes focused on the requested task.
