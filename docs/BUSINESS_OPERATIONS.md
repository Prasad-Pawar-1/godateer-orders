# Business operations

ADMIN and SUPER_ADMIN can open Staff overview at `/admin`. The page loads one response from `GET /api/admin/dashboard`. PostgreSQL aggregates the metrics and returns the five newest orders in a consistent read-only snapshot. The page does not poll.

| Metric | Definition |
| --- | --- |
| Registered customers | Accounts currently assigned CUSTOMER, including unverified and disabled accounts |
| Total orders | All placed order records across every status |
| Awaiting confirmation | PLACED orders |
| Active orders | CONFIRMED, PREPARING or OUT_FOR_DELIVERY orders |
| Delivered, cancelled and failed | Orders in DELIVERED, CANCELLED and DELIVERY_FAILED, respectively |
| Collected COD | Sum of the full order total in integer paise for DELIVERED orders with COLLECTED payment |
| Low-stock and out-of-stock SKUs | Active SKUs with 1 to the configured catalogue threshold, or zero packets, respectively |
| Customers with completed orders | Distinct account IDs with at least one delivered order |
| Repeat customers | Distinct account IDs with at least two delivered orders |

Set `APP_ORDERS_STAFF_RECIPIENTS` to a comma- or semicolon-separated list of staff mailboxes in the PowerShell session that launches Spring Boot. With the dev profile, you can also set `APP_ORDERS_STAFF_RECIPIENTS=staff@example.test` in the ignored `backend/config/application-local.properties` file. Start the backend from `backend` for this local file to load. Leave both sources unset to disable staff delivery. On startup, check for `staff_order_notification_recipients_configured` and the recipient count. Missing and invalid configuration is logged without email addresses.

The order-placement notice uses existing SMTP settings. Each recipient gets a separate message with their own To address and the subject “New COD order”. It includes SKU packet counts, the INR total and instructions for finding the order in the workspace. A matching idempotent replay schedules no notices. Delivery is best effort after commit and has no automatic retries. Notification logs record scheduling, internal order ID, audience and outcome.

## Failed delivery

For `OUT_FOR_DELIVERY` orders, staff can submit `DELIVERY_FAILED` using the existing status endpoint. Supply a reason of up to 500 characters and a `returns` array with one `{sku, sellable, unsellable}` entry per ordered SKU. Counts must be explicit nonnegative integers and add up to the order-line quantity. Enter only physically received packets fit to resell as sellable. Missing, damaged and unsafe packets belong in the unsellable count. Only positive sellable counts create stock movements. The order keeps payment pending. The status history records the actor, time and internal reason. Staff can inspect both counts. Customers see the failed status and receive a post-commit notice without the internal reason.

The service locks the order and locks the affected products in product-ID order. Return counts, inventory balances, ledger entries, order status and audit history commit together. Repeated or concurrent submissions conflict after the first transition. A failed delivery is terminal in this scope.

## Manual checklist

Use disposable PostgreSQL and Mailpit with a staff mailbox configured.

1. Place an order and confirm receipt of both the customer mail and staff notice. Retry with the same idempotency key and confirm no extra notice.
2. Compare Staff overview with the orders list and inventory. Check the awaiting-confirmation and failed-delivery shortcuts. Confirm both staff roles can see the page and a customer receives 403 from the API.
3. Confirm and dispatch a two-packet order. Report one sellable and one unsellable packet, add a reason, and submit. Confirm the stock rose by one, the ledger identifies the adjustment, the history shows the actor and reason, and the customer received a failed-delivery notice.
4. Retry the same failed-delivery update from another tab. Confirm it conflicts and neither the stock nor collected COD increases. Deliver two other orders for the same customer and confirm the repeat-customer count increases once.
5. On a narrow viewport, check that filters, return fields, validation feedback and the confirmation action remain reachable by keyboard.
