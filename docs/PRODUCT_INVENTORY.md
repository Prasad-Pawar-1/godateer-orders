# Product and inventory management

ADMIN and SUPER_ADMIN can open **My account → Admin dashboard → Manage products and stock**. The public catalogue continues to show only active products and now indicates whether each pack is in stock. Customers do not receive exact inventory quantities or movement history.

## API

All staff calls use the existing bearer authentication. The Angular client sends CSRF proof on writes. Spring Security retains its existing bearer-request CSRF exemption, and the cookie-based authentication flow still requires CSRF proof. Staff responses are not cached.

| Endpoint | Contract |
| --- | --- |
| GET `/api/admin/products` | List products with `query` for name or SKU, `status` of `ACTIVE` or `INACTIVE`, `sort` of `name`, `sku`, `price`, `stock` or `updated`, and `direction` of `asc` or `desc`. Zero-based `page` and `size` default to 0 and 20. |
| POST `/api/admin/products` | Create a pack with `sku`, `name`, `description`, `packWeightGrams` and rupee `price`. Returns 201. The SKU is uppercased. The SKU and pack weight are fixed after creation. New packs start inactive at zero stock. |
| PUT `/api/admin/products/{id}` | Update `name`, `description`, rupee `price` and `active`. A supplied `packWeightGrams` must match the stored weight. An attempted change returns 409 and leaves the product and stock history intact. The response includes current stock, integer paise and timestamps. |
| POST `/api/admin/products/{id}/adjustments` | Record `type` of `ADD`, `REDUCE` or `ADJUST`, whole-packet `quantity` and `reason`. For `ADJUST`, quantity is the counted balance and `expectedQuantity` is required. Returns 201. The server identifies the actor. |
| GET `/api/admin/products/{id}/movements` | Page through movements in newest-first order. Includes type, signed delta, previous and resulting balances, reason, account ID and time. |
| GET `/api/products` | Public active catalogue. Existing fields are preserved and `inStock` is added. |

Invalid inputs return 400. Duplicate SKUs or slugs and incompatible stock changes return 409. Missing products return 404. Unauthenticated reads return 401. Role or CSRF failures return 403.

## Migration and consistency

Liquibase converts the existing paise column to PostgreSQL `NUMERIC`. The staff API converts rupees to integer paise using `BigDecimal` and rejects fractional paise. The integer-paise response range remains the same. Before upgrading, check whether any existing product has `price_paise = 0` and assign a business-approved positive price if so. The migration fails on such rows without rewriting their prices. Existing products start at zero packets. The local catalogue fixture does not reset inventory.

A product row owns its initial zero balance. Each movement locks that row, validates against its current balance, and updates the balance and inserts the ledger entry in one transaction. Counted balances additionally reject a stale expected quantity. Movement history has no edit or delete endpoint. Product metadata edits use last-write-wins, and page rows and counts can briefly differ under concurrent writes.

## Manual verification

1. Use the [local setup](../README.md) with a disposable database. Sign in as ADMIN or SUPER_ADMIN and open **Manage products and stock**.
2. Create separate SKUs for 200 g and 500 g packs. Check duplicate-SKU and invalid-price handling. Activate one pack and confirm its size, price and out-of-stock label on the home page. Existing catalogue SKUs retain their branded images.
3. Add packets with a reason and confirm the movement. Check that the active pack shows in stock. Reduce the full balance and confirm it shows out of stock. Try another reduction and verify the balance and history stay unchanged.
4. Open the same inventory in two staff tabs. Record a change in one tab, then try saving an absolute count from the other. Reopen inventory to see the latest balance after the conflict.
5. Sign in as CUSTOMER and confirm the catalogue is accessible and the staff products route is denied.

### UI review

- At approximately 375 px and desktop width, use **Catalogue** from the home navigation and **Browse catalogue** from your account. Confirm active packs show weight, price and a text availability label.
- Tab through sign-in, signup, verification resend and both invitation forms. Submit an empty form and verify focus, inline errors and required markers. Enter mismatched invitation passwords and verify the error is attached to the confirmation field.
- Scroll to a product and choose **Edit product**. Check that the dialog opens with the product name focused, shows the existing weight as read-only, and returns focus on Escape. Create a separate SKU for a different pack size.
- Retry a failed list request and check a duplicate administrator invitation or SKU. Check that stock requires confirmation and a reason and that the resulting movement is displayed.
