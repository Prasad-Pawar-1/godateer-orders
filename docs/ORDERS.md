# Cash-on-delivery orders

Checkout validates an owned delivery address and the current cart. A ready checkout returns a revision that covers the selected address, product identities, quantities and current prices. Delivery costs zero. Orders start **PLACED** with COD payment **PENDING**.

| API | Contract |
| --- | --- |
| POST `/api/customer/orders` | Requires a UUID `Idempotency-Key` header and `{ addressId, revision }`. A successful placement or matching replay returns the order. A changed cart, price, address or conflicting key returns 409. |
| GET `/api/customer/orders` | Customer history, 20 entries per zero-based `page`. |
| GET `/api/customer/orders/{id}` | Owned order details and timeline. Other customers receive 404. |
| PATCH `/api/customer/orders/{id}/cancel` | Cancel an owned PLACED order with `reason`. |
| GET `/api/admin/orders` | Staff listing with `query`, `status`, inclusive ISO dates `from` and `to`, `direction` and `page`. |
| GET `/api/admin/orders/{id}` | Staff order details and timeline. |
| PATCH `/api/admin/orders/{id}/status` | Staff send `expectedStatus` and `status`, plus `reason` for cancellation or `cashCollected: true` for delivery. |

Staff move orders through **PLACED → CONFIRMED → PREPARING → OUT_FOR_DELIVERY → DELIVERED**. Staff can cancel before dispatch. Customers can cancel only while PLACED. Cancellation restores inventory once and leaves COD payment pending. Delivery requires explicit cash confirmation.

Liquibase adds order, item and history tables. An order number comes from a database sequence, so numbers can have gaps. Order lines retain product names, package weights, SKUs, units and integer-paise prices. The order retains the delivery address and contact snapshot. Historic reads use those snapshots. Placement locks the customer and products in ID order, verifies inventory and serviceability, then writes the order, ledger, stock and cart changes together. Cancellation locks the order before locking its products and writes the status, stock restoration and ledger atomically. Idempotent replays are resolved before examining the current cart.

Checkout keeps the request key and submitted revision in same-tab browser storage for retry after an uncertain response. If storage is unavailable, retries remain possible while checkout stays open. Email runs after commit using SMTP and is best effort. A replay does not send another email. Order placement does not support online payment, partial cancellation or returns.

## Manual checks

See [Business operations](BUSINESS_OPERATIONS.md) for Staff overview, staff order email configuration, and failed-delivery reconciliation after dispatch.

Restart Spring Boot from the same feature branch as the Angular app. An older server can return a cart-ready checkout without the order revision needed for submission.

1. With a disposable database, enable a PIN and stock an active SKU. Sign in as a customer and place a COD order. Check the confirmation page, zero delivery charge, empty cart, stock deduction and placement email in Mailpit.
2. In a second customer session, compete for the final packet. Check that the losing cart is preserved. Change a price after opening checkout and confirm the old review is rejected. Repeat a request with the same key after a simulated timeout and verify one order and one stock movement.
3. Cancel one PLACED order with a reason and confirm inventory is restored once. Use the staff dashboard on another order to confirm, prepare, dispatch and deliver it. Check payment is pending until cash collection is confirmed, and confirm that dispatched or terminal orders cannot be cancelled.
