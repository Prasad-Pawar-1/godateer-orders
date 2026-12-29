# Shopping cart and checkout preview

The catalogue stays public. Customers can add packets after signing in, review their cart, and validate a checkout preview. Each packaging SKU has one cart line. A cart is shared across sessions and devices. Same-origin tabs for the active account receive change notifications without credentials or cart data.

## API and storage

| Method and endpoint | Behavior |
| --- | --- |
| GET `/api/customer/cart` | Return the customer's current cart, stock flags, price-change flags, packet count and totals in integer paise. |
| POST `/api/customer/cart/items/{productId}` | Increment by a positive whole-packet `quantity`. |
| PUT `/api/customer/cart/items/{productId}` | Replace `quantity` and acknowledge the current price using `expectedPricePaise`. The server still calculates pricing. A stale price returns 409. |
| DELETE `/api/customer/cart/items/{productId}` or `/api/customer/cart` | Remove one line or clear the cart and return the updated cart. |
| GET `/api/customer/checkout?addressId={id}` | Preview the cart at current prices, address availability, zero delivery charges, final total and readiness. Omit the ID to preselect an eligible default. Foreign addresses return 404. |
| GET and POST `/api/admin/serviceable-pins` | List PIN codes, 20 per page, or add a valid six-digit `pinCode`. Duplicates return 409. |
| PATCH `/api/admin/serviceable-pins/{id}` | Set the PIN's `enabled` status. |

The additive Liquibase changeset creates customer/product cart rows and staff-managed PIN codes. It seeds no locations. The customer row lock serializes cart edits, and the composite key prevents duplicate lines. A share lock on the product checks stock during each cart write without changing inventory. Checkout runs against one database snapshot. Requests derive the customer from the principal, and the role-scoped APIs use the existing bearer and CSRF client flows. The cart allows up to 100 distinct SKUs and 10,000 packets per SKU.

Unavailable items remain visible until adjusted or removed. On the public catalogue, `APP_CATALOGUE_LOW_STOCK_THRESHOLD` defaults to 5. Only positive quantities at or below the threshold are disclosed as `lowStockPackets`. Zero displays a disabled **Out of stock** button, and higher quantities display **In stock**. Stock conflicts trigger an availability refresh. Changed prices require acknowledgment before the preview is ready. Delivery charges are currently zero. A ready preview does not create an order, guarantee stock, reserve anything, or collect payment.

## Manual verification

1. In a disposable dev database, sign in as staff, add a valid delivery PIN code under **Manage serviceable PIN codes**, and stock an active SKU.
2. Browse signed out and select **Add to cart**. Confirm sign-in feedback. Sign in as a customer, add the same SKU twice and verify one line and two packets. Open a second tab with the same session and verify the badge and lines update.
3. Change the product price as staff in a separate browser profile. Refresh the cart, verify the new price is flagged, then accept it. Reduce stock or deactivate the product and confirm checkout readiness fails while the cart line remains.
4. Open **Checkout**. Add a saved address if necessary, then return and confirm a serviceable default is selected. Try a nonserviceable address and verify that order placement is disabled. Check the zero delivery charge and the server-calculated total. For placement and cancellation, see [Cash-on-delivery orders](ORDERS.md).
