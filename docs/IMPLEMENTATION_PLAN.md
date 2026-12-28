# Godateer Orders implementation plan

## 1. Current architecture and implementation

This four-sprint roadmap records the pre-Batch 1 architecture and the Batch 1 identity changes below. The merged authentication and read-only catalogue are the baseline for subsequent batches. The local fixture supplies three trial-price products. Production receives the catalogue schema through Liquibase and requires separately managed product data.

| Area | What exists and what to reuse |
| --- | --- |
| Backend | Java 21 and Spring Boot 4.0.10 with Spring MVC, Security, PostgreSQL, Liquibase and the Maven Wrapper. The auth and catalogue repositories use JDBC even though the POM also includes JPA. Continue with JDBC where explicit SQL and locking matter. [POM](../backend/pom.xml) |
| Registration | The service validates input, normalizes email, uses Argon2id and persists a literal `CUSTOMER` role. Duplicate registration gets the same public response. Email verification tokens are hashed and single-use, with a 30-minute expiry and proof of the signup password. SMTP delivery is scheduled after commit. [Registration](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerRegistrationService.java) · [Account repository](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerAccountRepository.java) · [Email verification](../backend/src/main/java/com/godateer/godateer_orders/customer/EmailVerificationService.java) |
| Sessions | Login uses a dummy password check for unknown accounts and generic credential errors. Access JWTs are signed with HS256 and validated for signature, subject, issuer, audience and expiry. They last 15 minutes. Refresh sessions default to seven days, store token hashes, and serialize rotation with a PostgreSQL family lock. Replays revoke the family. Logout revokes refresh capability, and existing JWTs retain their remaining lifetime today. [Login](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerLoginService.java) · [JWT issuance](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerAccessTokens.java) · [Refresh](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerRefreshService.java) |
| Security | The stateless filter chain permits selected public routes, requires authentication for `GET /api/auth/me`, and denies other requests by default. Cookie-based login, refresh and logout require the CSRF header and cookie. The browser refresh cookie is HttpOnly and Secure by default. Local `dev` uses HTTP. The JWT currently carries the stable account ID as subject and no role. Credential lookup filters by CUSTOMER and login checks verification before issuing a session. Profile lookup filters for verified customers, and refresh reuses that customer-only profile check. [Security configuration](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerSecurityConfiguration.java) · [Auth controller](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerAuthController.java) |
| Angular | Standalone components and lazy routes for login, registration and account. Access tokens live in memory. The account guard restores the session on reload, and the interceptor currently covers only same-origin `GET /api/auth/me`, shares one refresh per tab, and retries once. Account renders basic identity and sign-out. Dev proxy forwards relative `/api/**`. [Routes](../frontend/src/app/app.routes.ts) · [Auth service](../frontend/src/app/auth/auth.service.ts) · [Guard](../frontend/src/app/auth/account.guard.ts) · [Interceptor](../frontend/src/app/auth/auth.interceptor.ts) · [Proxy](../frontend/proxy.conf.json) |
| Catalogue | The public endpoint reads active products in ID order. SQL enforces unique slug and SKU, positive pack weight and nonnegative integer paise. Angular renders loading, empty and retry states and maps the three SKU photos to branded cards. No inventory or availability API exists. Local fixture upserts by slug and supplies trial prices. [Catalogue repository](../backend/src/main/java/com/godateer/godateer_orders/catalogue/ProductRepository.java) · [Fixture](../backend/fixtures/local-catalogue.sql) · [Home](../frontend/src/app/home.ts) · [Product card](../frontend/src/app/product-card.ts) |
| Migrations and verification | The master changelog validates legacy Flyway baselines, retains V1/V2 SQL and adds refresh tables. The merged changelog includes verification resend, products and SKU changesets. Existing suites cover auth, refresh concurrency, schema adoption and catalogue. PostgreSQL integration tests require explicitly configured disposable databases. Angular tests use Vitest and HTTP mocks. [Changelog](../backend/src/main/resources/db/changelog/db.changelog-master.xml) · [Backend tests](../backend/src/test/java/com/godateer/godateer_orders/GodateerOrdersApplicationTests.java) · [Baseline tests](../backend/src/test/java/com/godateer/godateer_orders/LiquibaseBaselineTests.java) · [Angular auth tests](../frontend/src/app/auth/auth.spec.ts) · [Local setup](../README.md) |

The [cart and checkout preview](SHOPPING_CART.md) are implemented. Order placement remains future work. For the implemented customer, staff and inventory contracts, see the feature notes below.

## 2. Technical debt and security gaps

- Before Batch 1, the role column was unrestricted and authentication was customer-only. Batch 1 resolves those gaps. Staff account management and recovery remain follow-up work.
- Angular shares one refresh within each tab and coordinates cookie operations across tabs with Web Locks where supported. Browsers without Web Locks can still experience replay revocation during simultaneous refreshes. Keep tokens out of shared browser storage.
- Registration mail runs in memory after commit. The resend endpoint provides recovery and enforces a cooldown. Apply deployment rate limits to public auth endpoints and keep credential failures generic.
- Staff actions will need access auditing and an operational recovery procedure. Review health details, local SMTP assumptions, signing-key rotation, access-token lifetime and expired token and session cleanup.
- The integration class combines authentication and catalogue tests. Extract reusable PostgreSQL and MVC setup as the first new feature test class needs it. README status still understates implemented features. Image mapping is currently a frontend SKU map. Document a supported fallback for new SKUs before adding admin catalogue editing.

## 3. Feature-based structure

Continue the modular monolith. Keep migration and transaction coordination in one backend deployment.

| Module | Responsibilities and existing starting point |
| --- | --- |
| `identity` | Shared account credentials, verification, JWT, session rotation, principal and authorities. Incrementally move the auth classes from `customer/` or introduce the boundary there first. Keep public URIs stable. |
| `customer` | Profile, contact number, owned addresses and dashboard query DTO. Expose address selection to checkout through a service that verifies ownership. |
| `catalogue` | Product reads, staff product writes and prices. Extend the current controller/repository with a service for writes. Keep stock changes in inventory. |
| `inventory` | Sellable balance, lock and adjustment operations, immutable movement ledger. Provide transaction-participating operations to checkout and cancellation. |
| `cart` and `order` | Cart editing and versioning. Checkout, idempotency, snapshots, customer queries, staff transitions and order history. Keep checkout orchestration in `order`. |
| `notification` | Order mail rendering and delivery. Reuse Spring mail configuration and sender conventions. Maintain a durable database outbox for order events when notifications ship. |
| `admin` | Staff dashboard and cross-feature read aggregation. Keep product, inventory and order rules in their owning modules. Avoid a generic admin repository with unrestricted access. |

Use the existing package root `com.godateer.godateer_orders`. Use feature-local controllers, services, repositories and immutable request/response records. Keep cross-module service contracts small and establish transactions at use-case boundaries.

## 4. Proposed schema and relationships

Append new changesets to the master changelog. Retain changeset IDs, logical paths and historical SQL even if an old name becomes less descriptive. Test both fresh install and upgrade, including a database where the catalogue changesets already ran.

| Table | Proposed change or key relationships |
| --- | --- |
| `customer_accounts` | Keep the physical table and IDs in Sprint 1. Treat it as a shared account store in code. Batch 1 constrains roles to `CUSTOMER`, `ADMIN` and `SUPER_ADMIN`, defaults existing accounts to enabled, and adds an authorization version. Keep email verification and global email uniqueness. |
| `customer_profiles` | Optional one-to-one contact extension keyed by account ID. Keep the current account name as source of truth. Store normalized mobile separately from any future verification timestamp. Add rows on first write so existing users need no fabricated phone data. |
| `delivery_addresses` | Many per customer. Owner FK, recipient/contact, address lines, locality, region, postal code, country, default flag and timestamps. Use a partial unique index for at most one default per account. Lock the owner row when changing the default and define a deterministic fallback on deletion. |
| `products` | Keep product ID, immutable SKU, slug, paise, pack grams and active flag. Add timestamps or an optimistic version for staff edits. Deactivate products in place to preserve references. |
| `inventory_balances`, `stock_movements` | One balance per immutable SKU via the product unique key, integer units and `CHECK (on_hand >= 0)`. Ledger entries record signed delta, reason, actor, timestamps and order/item references where applicable. Prevent duplicate order debit or restoration with a unique movement key per order line and movement kind. |
| `carts`, `cart_items` | One persistent cart per customer with a version. A cart has many product items and one row per product, with positive bounded quantities. The cart carries quantities rather than price guarantees. |
| `orders`, `order_items` | Customer FK, status, currency, COD method, server totals in integer paise, timestamps and an embedded delivery/contact snapshot. Order items capture SKU, name, pack grams, quantity, unit price and line total independently of future product edits. Use bounded arithmetic and bigint totals. |
| `order_idempotency` | Unique customer and idempotency key, canonical checkout request fingerprint and resulting order FK. Commit the key and result together with the order. Define retention longer than the client retry horizon and preserve requests across response loss. |
| `order_status_history`, `notification_outbox` | Append-only transition ledger with actor and timestamps. An outbox row refers to an order event and tracks attempts, due time and delivery outcome, with a unique event-recipient-template key. |

Use indexed owner FKs and query indexes for customer order history, staff filtering, and inventory lookups. Keep account deletion, anonymization, and order retention explicit before implementing cascading behavior for commercial records.

## 5. Proposed REST contracts and authorization

Keep auth contracts and relative URLs. Use DTOs and stable IDs, with error responses aligned to the Problem Details pattern in [CustomerAuthController](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerAuthController.java). Use 400 for invalid values, 401 for missing/invalid authentication, 403 for authenticated wrong-role requests or invalid CSRF proof, 404 for inaccessible customer-owned IDs, and 409 for conflicts such as stale carts, insufficient stock or invalid transitions. Include a stable problem code and safe field errors where useful. Preserve existing public registration and login messages.

| Sprint | Contract | Access and behavior |
| --- | --- | --- |
| Existing | `POST /api/auth/register`, `POST /api/auth/verify-email`, `POST /api/auth/resend-verification`, `GET /api/auth/csrf`, `POST /api/auth/login`, `POST /api/auth/refresh`, `POST /api/auth/logout` | Public route entry. Cookie-based mutations require existing CSRF proof and refresh/logout use the current cookie where applicable. Public registration always creates CUSTOMER. |
| 1 | `GET /api/auth/me` | Verified, enabled CUSTOMER, ADMIN or SUPER_ADMIN. Returns ID, name, email and the server-authoritative `role`. |
| 1 | `GET /api/customer/dashboard`, `GET/PATCH /api/customer/profile` | CUSTOMER, derived from the authenticated subject. Profile writes allow name and mobile only. Verification or credential changes get separate flows. |
| 1 | `GET/POST /api/customer/addresses`, `GET/PATCH/DELETE /api/customer/addresses/{id}`, `PUT /api/customer/addresses/{id}/default` | CUSTOMER and owner. Create returns 201. Default selection is idempotent and atomic. Delete returns 204. |
| 1, Batch 2 | `GET/POST /api/admin/accounts`, `POST /api/admin/accounts/{id}/resend`, `PATCH /api/admin/accounts/{id}/status` | SUPER_ADMIN only. Targets are ADMIN accounts. See [API and manual checks](./ADMIN_MANAGEMENT.md). |
| 1, Batch 2 | `POST /api/auth/accept-admin-invitation` | Public with CSRF proof. A valid invitation activates the reserved ADMIN account. |
| 1 and 4 | Angular `/admin` | ADMIN or SUPER_ADMIN. The dashboard shows operator identity and authorized navigation. Add measured aggregates in Sprint 4. |
| Existing and 2 | `GET /api/products` | Public active catalogue. Add coarse availability without disclosing exact warehouse counts. Preserve the existing array contract. |
| 2 | `GET/POST /api/admin/products`, `GET/PATCH /api/admin/products/{id}` | ADMIN or SUPER_ADMIN. Filter by active state or query text, update price and activation with conflict detection. |
| 2 | `GET /api/admin/inventory`, `POST /api/admin/inventory/{sku}/adjustments`, `GET /api/admin/inventory/{sku}/movements` | ADMIN or SUPER_ADMIN. Require a signed delta and reason for adjustment. Return resulting balance and movement identity. |
| 3 | `GET /api/customer/cart`, `PUT/DELETE /api/customer/cart/items/{productId}` | CUSTOMER and owner. PUT sets an absolute quantity. Return current cart/version and server quote hints. |
| 3 | `POST /api/customer/orders` | CUSTOMER. Request contains owned address ID, cart version and COD method plus an `Idempotency-Key` header. Server calculates prices, places the order and returns 201 with confirmation. Same key and fingerprint replay the same order. |
| 4 | `GET /api/customer/orders`, `GET /api/customer/orders/{id}`, `POST /api/customer/orders/{id}/cancel` | CUSTOMER and owner. Detail and cancel use the existing order identity, with cancellation eligibility enforced server-side. |
| 4 | `GET /api/admin/orders`, `GET /api/admin/orders/{id}`, `POST /api/admin/orders/{id}/transitions` | ADMIN or SUPER_ADMIN. Filter by status/date and validate every transition against the state machine. |

Use capped page sizes and allowlisted sorts with ID tie-breakers for newly paginated lists. Protect staff operations with `ROLE_ADMIN` or `ROLE_SUPER_ADMIN`, staff account provisioning and disabling with `ROLE_SUPER_ADMIN`, and customer endpoints with `ROLE_CUSTOMER` in the Spring Security chain. Scope every owned query and mutation by subject in the service/repository as well. Keep the deny-by-default fallback. Add explicit routes and methods, and retain CSRF safeguards for cookie flows. For bearer-only writes, make an explicit CSRF policy decision and test it. A blanket API exemption would also expose cookie endpoints to cross-site requests.

## 6. Angular composition

| Routes | Components and services |
| --- | --- |
| `/`, `/register`, `/login` | Keep Home, ProductCard and registration. Extract shared navigation only as needed. Show signed-in account/storefront links from session state. Offer a role-aware login destination and validate return URLs against local routes and allowed roles. |
| `/account`, `/account/profile`, `/account/addresses` | Customer shell, dashboard cards based on real profile/address data, profile form and address list/editor. Reuse auth form patterns, loading/error states, and `AuthService` session restoration. Avoid a buyer dashboard link for staff. |
| `/admin`, `/admin/products`, `/admin/inventory`, `/admin/orders` | Lazy staff shell and role guard. Add each feature route when backed by an endpoint. Use separate typed services for staff queries and writes, responsive lists, accessible form errors, and explicit retry or save outcomes. |
| `/cart`, `/checkout`, `/account/orders/:id/confirmation`, `/account/orders`, `/account/orders/:id` | Typed cart and checkout services, existing address selection, server-confirmed totals, order read service, and confirmation/detail components using snapshots. |

Extend `AuthService` to expose a shared session/profile signal, clear it on logout and failed restoration, and fetch `/me` after login or refresh before a role-sensitive redirect. Guards wait for a common restoration/profile request. Extend the interceptor with an explicit same-origin protected path/method policy covering new endpoints. Preserve the single in-flight refresh and one retry maximum. Keep automatic retry for safe reads. For checkout retry, send the same key and canonical intent. Staff and customer write controls should avoid blind automatic replay and show actionable errors. Use the current [cream/olive product styling](../frontend/src/app/product-card.scss), [global tokens](../frontend/src/styles.scss), [branded assets](../frontend/public/catalogue/) and responsive layout patterns.

## 7. Sprint stories, criteria and order

### Sprint 1 — Customer experience and admin access

#### Batch 1 implemented — Shared identity and owner provisioning

1. **Migration.** A new Liquibase changeset preserves the physical account table, IDs, credentials, email verification and session relationships. Existing rows default to enabled and authorization version zero. A role or enabled-status change increments the version and revokes refresh families in the same database transaction. [Schema](../backend/src/main/resources/db/changelog/add-shared-account-authorization.sql) · [Invalidation trigger](../backend/src/main/resources/db/changelog/invalidate-account-sessions.sql)
2. **Authentication and authorities.** The existing login, refresh, logout and `/me` contracts support all three roles. The server looks up the current verified and enabled account after JWT validation and compares its authorization version. Older access tokens without that claim remain usable only for unchanged customers. Login checks the version again before creating a session, and role changes or disablement invalidate older access and refresh credentials. Account management requires SUPER_ADMIN, business operations accept ADMIN or SUPER_ADMIN, and customer routes require CUSTOMER. [Security configuration](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerSecurityConfiguration.java) · [Refresh service](../backend/src/main/java/com/godateer/godateer_orders/customer/CustomerRefreshService.java)
3. **First owner.** The business owner is the first SUPER_ADMIN. The one-shot non-web Java console command requires an operator to verify control of a separate staff mailbox and attest to that check. The database enforces one SUPER_ADMIN even under concurrent attempts. Existing emails are refused, including customer emails. Public registration still creates CUSTOMER. [Operator instructions](../README.md#provision-the-first-super_admin)
4. **Frontend compatibility.** The account model reads the role from `/me` and can show the signed-in staff role while preserving sign-out and session restoration. Role-specific screens, staff account APIs and dashboard navigation belong in Batch 2. [Account](../frontend/src/app/auth/account.ts)

#### Batch 2 — Staff and customer features

Administrator management adds an owner-only account list, invitation, resend and enablement controls. Staff are invited into disabled ADMIN accounts. Acceptance sets the password and activates the account in one transaction. Status changes use the existing authorization-version and refresh-revocation trigger. The Angular staff dashboard and owner-only management page are lazy-loaded. [Details and manual testing](./ADMIN_MANAGEMENT.md)

Customer account management adds a staff customer directory, self-service profile and address editing, and password change and recovery. The implemented contracts and operational limits are in [Customer account management](CUSTOMER_MANAGEMENT.md).

1. **Profile/contact and addresses.** Add profile and address changesets separately. Validate names, mobile format and delivery fields server-side, and make mobile verification state explicit. Use the account-row lock for default selection and avoid transferring ownership from DTO input. **Acceptance:** customers update only their own profile, manage only their own addresses, and cannot end with competing defaults under concurrent edits. Existing customers can still sign in without mobile or address. Make mobile mandatory at checkout and let customers save a primary delivery address.
2. **Navigation and dashboards.** Reuse the Angular session restoration flow and add role-aware guards and accessible responsive navigation. Show name, profile completeness and address summaries for buyers. Expose only working admin entry points and a real signed-in identity. **Acceptance:** reload and sign-out remain functional, direct navigation to wrong-role routes is blocked, and dashboards render meaningful empty and error states.

### Sprint 2 — Product and inventory management

The first inventory slice implements staff product management, per-SKU stock movements and public availability. See [Product and inventory management](PRODUCT_INVENTORY.md) for the implemented contracts, manual checks and consistency boundaries.

1. **Staff catalogue.** Extend the product module with creation, editing, price and activation commands. Use optimistic version checks on staff edits and retain stable SKU references. Start inventory balances at zero and keep newly created products inactive until explicitly activated. **Acceptance:** historical identities remain stable, invalid weights/prices and duplicate identifiers fail cleanly, and inactive products disappear from public reads.
2. **Stock and history.** In one transaction, lock/update the balance and append a movement with actor and reason. Use row locking or a conditional update with affected-row validation. All inventory writes go through this boundary. **Acceptance:** additions and corrections reconcile, simultaneous adjustments cannot make stock negative, and authorized staff can page/filter movements.
3. **Availability.** Join active catalogue records to balances for a coarse availability state. Treat missing balances as unavailable until initialized. Preserve fixture and packaged product imagery. **Acceptance:** zero stock displays readable unavailability, positive stock changes are reflected, counts remain private, and filtering/sorting are stable.

### Sprint 3 — Cart and transactional COD checkout

1. **Persistent cart.** Save customer quantities and cart version across sessions. Serialize cart edits and checkout on the cart row or enforce version checks with reliable conflict responses. **Acceptance:** customers add, update and remove their own items. Inactive or insufficient-stock items get actionable errors. Cart changes alone leave stock unchanged.
2. **Checkout.** In one transaction claim the customer/key with a unique insert, resolve duplicate requests, lock and validate the cart and selected address, and read current products/prices. Lock relevant product and stock rows in stable ID/SKU order, then verify active state and available quantities. Snapshot products and address, calculate amounts server-side, insert order/history, debit stock, append movements and clear the cart. Return after commit. Consistent lock ordering must also apply to staff write paths. **Acceptance:** client prices never control totals, competing buyers cannot oversell, failures roll back order and stock, and exact replay after a lost response returns the original order. Same key with changed intent returns a conflict. Concurrent checkout with different keys must fail on a stale or cleared cart after the first succeeds.
3. **Confirmation.** Display the persisted confirmation by issued order ID. Offer a clear response to a changed quote and out-of-stock outcome. **Acceptance:** customer sees the committed snapshot and confirmation survives reload. Cart prices and availability remain advisory until commit.

### Sprint 4 — Order management and stabilization

1. **History and fulfilment.** Add owner-scoped customer reads and staff queries. Start with a proposed graph of `PLACED → CONFIRMED → OUT_FOR_DELIVERY → DELIVERED`, plus eligible `CANCELLED` branches to confirm with the owner. Centralize transition validation in the order service. **Acceptance:** invalid, repeated, and stale transitions have explicit outcomes, every valid step has history, and only authorized actors can act.
2. **Cancellation.** Lock the order, check eligibility and state, then restore stock and write unique restoration movements in the same transaction as the cancellation and history event. Lock inventory in the same order as checkout. **Acceptance:** concurrent staff/customer attempts can restore each line at most once, repeated cancellation is safely handled, and cancelled orders cannot advance.
3. **Notifications and metrics.** Commit status events and an outbox row with the order transaction. Send email outside locks through the existing mail infrastructure using bounded retry and observable failures. Delivery may be repeated after a worker crash unless the provider supports deduplication. Compute metrics directly from stored status/timestamps with documented date and cancellation rules. **Acceptance:** transient mail failure does not roll back or duplicate an order, and dashboard numbers reconcile with order records.

## 8. Dependencies, trade-offs and commit boundaries

- **Baseline first.** Build subsequent changes on the merged authentication and catalogue. Keep staff account management, profile and address APIs, and the Angular shell in independently testable batches with backwards-compatible API changes.
- **Inventory before orders.** Land product writes with validation, then inventory schema and movement commands, then public availability. Land cart separately, followed by checkout migration and transactional service with concurrency tests, then checkout UI and confirmation. Land Sprint 4 transition/cancellation and history together, followed by notification outbox, real metrics, and regression tests.
- **One database transaction for business invariants.** PostgreSQL locking adds contention for scarce SKUs, which is appropriate at this scale. Keep SMTP and remote work outside locks. An idempotency key identifies one checkout intent and a stock ledger identifies each debit/reversal. Neither replaces validation of state and ownership.
- **One account store with one role per account.** Preserves global email uniqueness, session FKs and verified customer data. A separate staff table or multi-role model adds lifecycle complexity. Revisit only if the business needs one email to carry both staff and buyer identities.
- **Snapshots and explicit operations.** Preserve product prices and delivery information even after profile or product edits. Prefer explicit status transition actions over generic status patches. Soft deactivation preserves history. No new queue, service split, or identity vendor is required for the planned slices.

## 9. Testing strategy

GitHub Actions runs **Backend tests** and **Frontend tests and build** independently on pull requests targeting `main` and pushes to `main`. The backend job provisions two disposable PostgreSQL 17 databases and requires non-skipped reports for both integration suites. The frontend job installs from the npm lockfile and runs the Angular unit tests and production build. Require both checks and human review before merging. [CI workflow](../.github/workflows/ci.yml) · [Development workflow](../AGENTS.md#feature-branches-and-pull-requests)

- Extend the existing disposable PostgreSQL workflow in the root README. Run `mvnw.cmd clean test` with both documented test database URLs and require a non-skipped integration count in CI. Test fresh, Flyway adoption and Liquibase upgrade with pre-existing catalogue and authenticated customer rows. Check checksums and preserved IDs, verified state and refresh relationships.
- Use backend unit tests for validation, role policy, price math and transition tables. Extend MockMvc security coverage for CUSTOMER/ADMIN/anonymous, switched roles, disabled users, cross-owner access, CSRF, disabled sessions and registration role injection. Use independent PostgreSQL transactions for default-address races, inventory contention, checkout key/contention races, rollback, and cancellation against parallel transitions.
- Extend Angular Vitest tests for session startup, CSRF, route guards, profile/address forms, delivery selection, failed saves, idempotent checkout retry and order history states. Run `npm.cmd run build` and `npm.cmd test -- --watch=false`. Add a small browser regression path covering sign-up/verification via local mail, role-aware sign-in, cart/COD, cancellation and sign-out. Test refresh expiry and multiple tabs.
- Manually check keyboard and assistive technology use, status announcements, visible focus, narrow phone and desktop layouts, errors on slow/disconnected networks, and correct currency/weight/snapshot wording. Validate on a staging deployment with production-like HTTPS, DB permissions and SMTP.

## 10. Release readiness and deferred features

Before opening to customers, confirm production ownership and HTTPS for one frontend/API origin, profile separation, secure cookie settings, secret rotation and staff access recovery. Use a backed-up PostgreSQL deployment with a tested restore, migration runbook, least-privilege application and migration roles, schema compatibility checks, and recovery procedures for partial deployments. Configure real SMTP and delivery monitoring. Add auth throttling, privacy-aware logging, audit trails for staff, metrics/alerts for API failure, stock conflicts and mail backlog, and documented retention and deletion of personal data. Test actual devices, admin authorization, and COD operational run-throughs before launch.

Defer online payments, promotion engines, multi-warehouse stock, guest checkout, courier or SMS integrations, image upload pipeline, advanced metrics, and service decomposition. Plan staff MFA or an approved equivalent before granting real operational privileges. Decide when customer mobile verification and password recovery are required for launch.

## Confirmed MVP decisions

- Product browsing is anonymous. Customers must sign in before adding to a cart.
- Home delivery and cash on delivery are the initial fulfilment and payment modes. There is no minimum order. Zero delivery fees are provisional.
- Successful order placement deducts stock. Customers may cancel only orders still in PLACED before confirmation. Staff cancellation before packing is provisional until the packing transition and eligibility rules are confirmed.
- Both ADMIN and SUPER_ADMIN can update product prices. Only SUPER_ADMIN can provision or disable additional ADMIN accounts.

## 11. Remaining decisions for the product owner

| Decision | Proposed starting position |
| --- | --- |
| Staff identities and recovery | Separate staff emails, named operators, approval for provisioning, documented recovery and MFA before production use. Confirm recovery, backup access and MFA policy. Additional ADMIN provisioning and disabling belong to SUPER_ADMIN. |
| Profile scope | Editable name and mobile, email as current sign-in identity. Confirm local phone format, whether mobile verification is required. Mobile is mandatory at checkout. |
| Delivery addresses | Confirm service area, supported postal codes, required recipient/contact fields, whether to auto-select the first address, and what happens when the default is deleted. |
| Catalogue and stock | Confirm approved selling prices, tax-inclusive display, pack as the stock unit, whether zero-stock products remain visible, stock adjustment reasons and any batch/expiry requirements. Current fixture prices are trial data. |
| COD checkout | Confirm delivery fees, tax handling, limits, serviceability, price-change consent and COD collection. No minimum applies. |
| Fulfilment and cancellation | Confirm packing and staff cancellation cutoff, reason requirements, failed delivery treatment and stock reconciliation. Customer cancellation is limited to PLACED before confirmation. |
| Communications and metrics | Confirm notification triggers, sender, recipients and language. Define daily timezone, cancellations, COD collection versus order value, and privacy retention. |

Next implementation batch is staff account management and owner-scoped profile and address APIs, followed by role-aware navigation and dashboards. Reuse the Batch 1 security boundary and keep the catalogue changes separate.
