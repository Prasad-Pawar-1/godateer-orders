# Administrator management

Administrators sign in through the existing login page. The account page links to the Godateer admin dashboard for `ADMIN` and `SUPER_ADMIN`. Only the owner sees the link to manage administrators. The backend independently authorizes every management request.

| Endpoint | Contract |
| --- | --- |
| `GET /api/admin/accounts` | Owner only. Accepts `query` for name or email, `status` of `PENDING`, `ENABLED`, or `DISABLED`, `sort` of `name`, `email`, or `status`, and `direction` of `asc` or `desc`. Pagination uses zero-based `page` and `size` of 1–100 (default 20). Returns `items`, `page`, `size`, and `total`. |
| `POST /api/admin/accounts` | Owner only. Accepts `name` and `email`. Returns `201` with the new ID or `409` if any account already owns the normalized email. |
| `POST /api/admin/accounts/{id}/resend` | Owner only. Queues a replacement for a pending invitation and returns `204`. Requests within five minutes return `429`. |
| `PATCH /api/admin/accounts/{id}/status` | Owner only. Accepts boolean `enabled` for an accepted ADMIN account. Returns `204`. Customer and owner IDs return `404`. |
| `POST /api/auth/accept-admin-invitation` | Public with CSRF proof. Accepts `token` and `password`. Returns `204` on success and `400` for an invalid, expired or used link. |

Management writes require bearer authorization. Invitation acceptance requires the existing CSRF cookie and header, even when an Authorization header is present. Invitations expire after 24 hours. The database stores the token hash and reserves the normalized email on a disabled ADMIN account. A resend replaces the link after the cooldown. Activation and consumption share a transaction, and email is queued after commit. If SMTP delivery fails, the owner can resend after the cooldown. Staff audit records contain the action and account IDs.

## Session and listing behavior

Use separate browser profiles to test different identities. Signing in replaces and revokes the refresh family presented by that browser. Tabs announce successful login and logout through BroadcastChannel and use Web Locks where supported. Browser storage holds change markers and a per-tab account ID hint. It holds no tokens. A stale tab asks for sign-in, and protected requests are never retried with another account's access token. If the browser cannot access the storage needed to check a reload safely, sign in again. Without Web Locks, simultaneous cookie operations can still cause session loss. Previously issued access JWTs can remain valid for up to 15 minutes, subject to the existing role and enabled-state invalidation.

List rows and totals are separate queries. During concurrent account changes, the total may briefly differ from the page. Refresh the list to reconcile it.

## Manual testing

1. Start the application against a disposable database and Mailpit using the [local setup](../README.md). Provision the first owner in that disposable database using the README instructions. For local Angular on port 4200, the default invitation URL is `http://localhost:4200/accept-invitation`. In deployed environments set `APP_ADMIN_INVITATION_PAGE` to the public HTTPS frontend route.
2. Sign in as the owner, go to **My account → Admin dashboard → Manage administrator accounts**, and invite a fresh email. Confirm it appears as **Invited** and a link arrives in Mailpit. Repeat the invite with a case variation and confirm the duplicate is rejected. Try a resend before and after five minutes and confirm that the previous link is replaced.
3. Open the current link and choose a password with 15–128 characters. Reopen the same link and check that a second submission is rejected. Sign in as the invited admin in a separate browser profile. Confirm the admin dashboard is accessible and the owner-only management route is denied.
4. From the owner session, filter and sort the list, then disable the admin. Reload the admin session and try signing in again. Both should require a valid enabled account. Use the owner session to re-enable the admin and confirm a fresh login works.
