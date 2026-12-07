# Supporter Pack Play Billing (#1052)

The Supporter Pack is a single non-consumable in-app purchase available only in Google Play builds (`-PplayDistribution=true`). GitHub and F-Droid builds (`-PplayDistribution=false`, the default) exclude the Google Play Billing dependency completely, omit `com.android.vending.BILLING`, and keep the existing Ko-fi support flow unchanged.

All core Hermes Mobile features, theme presets, Material You, and standard launcher shortcuts remain free in every distribution.

## Product configuration in Google Play Console

Create one non-consumable one-time product in Play Console under **Monetize with Play > Products > One-time products**:

| Field | Value |
| --- | --- |
| Product ID | `supporter_pack` (`SUPPORTER_PACK_PRODUCT_ID`) |
| Type | One-time product (non-consumable) |
| Base price | US $4.99 |
| Storefront pricing | Play-localized prices enabled for all target countries/regions |
| Status | Active (after uploading a build with `com.android.vending.BILLING` to an internal/closed test track) |

The app never hardcodes `$4.99` on the purchase button. It renders `ProductDetails.oneTimePurchaseOfferDetails.formattedPrice` returned by Google Play for the user's storefront.

## Shared entitlement lifecycle

- **Single source of truth**: `SupporterPackManager` initializes in `HermesControlApp.onCreate()` and refreshes in `MainActivity.onResume()`. It publishes to `SupporterPackAccess`, which drives `LocalSupporterPackEntitled` (custom accent theme, alternate launcher icons) and home-screen widgets.
- **Purchase success**: Play delivers `PurchaseState.PURCHASED`. The controller calls `acknowledgePurchase` before publishing `SupporterAccess.Granted`, preventing Google Play's 3-day auto-refund window. If acknowledgement fails transiently, access stays `RestoreRequired` with an actionable retry until confirmed.
- **Cancellation**: `BillingResponseCode.USER_CANCELED` keeps `SupporterAccess.NotOwned` and displays a neutral cancellation message.
- **Pending payment**: Enabled via `PendingPurchasesParams.Builder.enableOneTimeProducts()`. While `PurchaseState.PENDING`, access remains `NotOwned`, the Buy button is disabled, and returning to the app (or tapping **Check status**) automatically acknowledges and unlocks once Play confirms payment.
- **Restore on reinstall / new device**: Cold launch, foreground resume, and the explicit **Restore purchase** action query `BillingClient.ProductType.INAPP` owned purchases for the active Google Play account. `ITEM_ALREADY_OWNED` on Buy also reconciles automatically.
- **Revocation / refunds**: When Google Play returns an authoritative `OK` with no active `supporter_pack` purchase for a previously granted device, `SupporterPackManager` clears the entitlement, publishes `SupporterAccess.NotOwned`, falls back from custom accent to the free preset, and resets any active alternate launcher icon back to Default. Transient offline/service errors publish `RestoreRequired` without resetting the user's launcher icon.

## Play test-account verification checklist

Verify with a signed Play bundle (`-PplayDistribution=true`) uploaded to an Internal or Closed testing track and a Google account added to **Play Console > Setup > License testing**:

| Scenario | Test instrument | Expected result |
| --- | --- | --- |
| Localized price display | Open **Settings > Supporter Pack** on a test account | Button shows Play-localized price (e.g. `$4.99` US or local currency). Ko-fi is hidden in Play builds. |
| Purchase cancellation | Tap Buy, press Back on Google Play sheet | Neutral "Purchase cancelled. You were not charged." banner; access stays `NotOwned`; core features remain usable. |
| Successful purchase | Test card, always approves | Purchase is acknowledged, status badge becomes **Active**, order ID is shown, and custom accent / widgets / icons unlock immediately. |
| Pending payment -> approved | Slow test card, approves after a few minutes | Shows **Payment pending** banner, Buy disabled, extras stay locked; returning to app after Play approval acknowledges and unlocks automatically. |
| Pending payment -> declined | Slow test card, declines after a few minutes | Returning to app / tapping **Check status** clears pending banner back to purchasable state; extras remain locked. |
| Reinstall / second device restore | Uninstall and reinstall (or install on second device with same Play account) | Auto-unlocks on launch or via **Restore purchase**; no double charge. |
| Refund / revocation | Refund test order in Play Console **Order management** (with "Remove entitlement"), then resume app | Status transitions to revoked, custom accent reverts to free preset, alternate launcher icon resets to Default, widgets lock, and core features stay free. |
| Offline / Play unavailable | Put device in airplane mode before verification or revoke Play Store network | Fails closed (`RestoreRequired`) without falsely granting or wiping an existing launcher icon on transient error. |
| GitHub / F-Droid parity | Build default APK without `-PplayDistribution=true` | No `com.android.billingclient` in APK/classpath, no `BILLING` permission in manifest, Ko-fi flow in Settings and What's New works unchanged. |
