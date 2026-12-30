# Godateer UI review

The storefront and staff workspace share the natural cream and forest palette, spacing, focus rings, controls and feedback styles. Angular routes retain their existing guards. The server-hosted verification page shares the visual treatment and keeps its existing verification script and form.

The shared header is the primary navigation. In the staff workspace, the sidebar is the single path between staff modules. Account actions are grouped into personal information, delivery, security and order history. Opening the editable profile or saved addresses loads those details only when needed. Returning from checkout opens saved addresses directly.

The official Godateer artwork is preserved byte for byte in `frontend/public/brand/godateer-original.webp`. The authentication lockup scales the complete bilingual artwork. The header, staff navigation and footer use the cropped emblem alongside readable text. The favicon uses a tighter crop of the mushroom illustration.

## Manual acceptance checklist

Use a disposable environment with Mailpit and customer, admin and super-admin test accounts. Check at 360, 390, 768, 1024 and 1440 CSS pixels. Repeat key steps with the keyboard and the reduced-motion preference enabled.

- **Storefront and navigation.** Confirm the three product images, pack sizes, prices and stock descriptions. Open and close the mobile menu, use Escape, follow a link, and confirm the active page and cart remain discoverable. Add a packet as a customer and check that the badge updates and survives a catalogue reload.
- **Authentication and account.** Check required-field messages and focus on invalid submission. Toggle password visibility and confirm the value is preserved. Register, open the verification link from Mailpit, and sign in. Check profile, password and address dialogs on mobile. Confirm sign-out and recovery in a second tab.
- **Cart and checkout.** Test stock depletion and a price change. Confirm checkout remains blocked until explicit resolution. Check address selection, totals and COD placement. Simulate a lost placement response, reload and verify that recovery hides normal checkout controls and retries the original request.
- **Orders.** Check customer history and status timelines. Cancel an eligible test order. As staff, process another order through delivery and confirm the cash-collection checkbox and corresponding feedback.
- **Staff.** Compare the ADMIN and SUPER_ADMIN menus. Open customer, product, stock-movement, PIN code and order pages at mobile and desktop widths. Verify filters, pagination, edit and adjustment dialogs, mobile scrolling and keyboard focus after dismissal.

Use WCAG 2.2 AA as the review target. Width checks and automated regressions cover specific behaviors and are not an accessibility certification.
