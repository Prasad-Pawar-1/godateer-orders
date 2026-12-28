# Customer account management

The staff dashboard links to **Customers** for ADMIN and SUPER_ADMIN. **My account → Manage profile and addresses** is for customers. Registered email stays read-only. Contact numbers are optional on the profile and required on saved delivery addresses.

| API | Access and behavior |
| --- | --- |
| GET `/api/admin/customers` | ADMIN or SUPER_ADMIN. Search name/email with `query`, filter by `verification` and `status`, and sort by `registered`, `name`, `email` or `status`. Use `asc`/ `desc`, zero-based `page` and `size` from 1 to 100. |
| GET `/api/admin/customers/{id}` | Staff customer details. Includes only the name, registered email, registration and verification dates, status and ID. |
| PATCH `/api/admin/customers/{id}/status` | Staff enable or disable a verified customer with `enabled`. Role-scoped queries return 404 for privileged or missing accounts. A real change records actor, customer, new status and timestamp. |
| GET or PUT `/api/customer/profile` | CUSTOMER, from the authenticated principal. PUT accepts `name` and optional `contactNumber`. |
| POST `/api/customer/password` | CUSTOMER. Requires `currentPassword` and `newPassword`. On success, sign in again. A security notice is sent to the verified registered address after commit. Delivery is best effort and does not affect the completed password change. |
| GET or POST `/api/customer/addresses` | CUSTOMER. Lists owned addresses or creates a new one. The first address becomes default. |
| PUT or DELETE `/api/customer/addresses/{id}` | CUSTOMER and owner. A missing or foreign address returns 404. |
| PUT `/api/customer/addresses/{id}/default` | CUSTOMER and owner. Atomically selects the default. |
| POST `/api/auth/forgot-password` | Public with CSRF proof. Accepts `email` and returns the same 202 for any syntactically valid email. |
| POST `/api/auth/reset-password` | Public with CSRF proof. Accepts `token` and `newPassword`, returns 204 on success and 400 for an invalid, used or expired link. |

Liquibase creates owned addresses, customer status history, a reset-token table, and profile columns. Registration dates recorded before this release are unavailable because prior schemas did not store them. Address mutations lock the owner row, and a partial unique index prevents two defaults. Deleting the default promotes the oldest surviving address by ID. Disabled accounts lose existing access and refresh sessions. Password changes and resets increment the authorization version, revoke refresh families, and invalidate outstanding reset links in the password transaction. Staff listing rows and totals can briefly differ under concurrent updates.

Recovery emails use the existing SMTP environment. Set `APP_AUTH_RESET_PAGE` to the public HTTPS Angular route in production. Without it, production does not send recovery links. The dev default is `http://localhost:4200/reset-password`. Links carry the token in the fragment, which the page removes on load. Only the SHA-256 token hash is stored. Links expire after 30 minutes. An eligible account can receive at most one replacement per five minutes, and the new link replaces the old one. Request admission is capped per application instance with bounded outstanding work. Use shared ingress throttling for a multi-instance deployment. Customer mobile numbers are validated for format and are not verified.

## Manual verification

1. Start the application with a disposable database and Mailpit using the [local setup](../README.md). Register two customers and verify both email addresses. In one profile, open **My account → Manage profile and addresses** and save a name and mobile number. Confirm the registered email stays fixed.
2. Submit an empty address form and check the first field gets focus. Add two addresses, switch the default, remove it, and check that the remaining address becomes default. Verify the other customer sees only their own addresses.
3. From separate staff and customer browser profiles, disable the customer from **Customers**. Confirm sign-in and session restoration fail for that customer. Re-enable them and confirm a fresh sign-in works.
4. In My Account, submit a wrong current password and check that Mailpit receives no security notice. Change the password successfully and check for a notice with the UTC event time and guidance for an unauthorized change. Confirm the original password and session stop working and that a new sign-in works.
5. Request recovery for a known and an unknown email and compare the confirmation text. Open the Mailpit link, reset the password, then try the same link again. Verify a fresh login works only with the new password.
