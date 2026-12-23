# NullSpy (Android)

100% on-device Android spyware scanner by **SolWhale Labs**. Built in Kotlin with **zero `INTERNET` permission** and zero telemetry.

App page & downloads: https://solwhalelabs.com/nullspy/

## What It Checks Locally

1. **Sideloaded / Non-Play-Store Apps**
   Inspects installed user packages via Android `PackageManager` and flags apps whose installer is not Google Play Store (`com.android.vending`).
2. **High-Risk Permission Combos**
   Flags user apps combining surveillance-grade capabilities:
   - Accessibility Service (`BIND_ACCESSIBILITY_SERVICE` or active in Android Accessibility Settings) + Overlay / SMS / Call Log / Location / Mic / Camera
   - Device Admin (`BIND_DEVICE_ADMIN` or active Device Admin) + sensitive permissions
   - Screen Overlay (`SYSTEM_ALERT_WINDOW`) + multiple sensitive data permissions
   - SMS + Call Log + Location / Mic / Camera clusters
3. **Known Stalkerware & Commercial Spyware Package Indicators**
   Matches installed package names locally (exact match) against `app/src/main/assets/stalkerware-indicators.json`: 615 Android package IDs taken verbatim from [AssoEchap/stalkerware-indicators](https://github.com/AssoEchap/stalkerware-indicators) (Coalition Against Stalkerware), commit `4261561` (20 Oct 2026).
4. **One-Tap Remediation**
   Tap **Open App Info** on any flagged app to open Android System Settings (`ACTION_APPLICATION_DETAILS_SETTINGS`) to inspect permissions, revoke access, or uninstall.

No match does not prove a device is uncompromised.

## NullSpy Pro (`v1.1.0`)

Optional Pro capabilities (unlocked via Google Play Billing in the `play` flavor: `nullspy_pro_monthly` at `$4.99/mo` or `nullspy_pro_lifetime` at `$19.99` one-time):

1. **Scheduled Auto-Scans (WorkManager)**
   Run the exact same 100% offline local scan engine automatically on a `Daily` or `Weekly` schedule (or `Off`), posting a local notification if a known indicator or high-risk permission combo is detected.
2. **New-Install Local Alerts**
   `PackageInstallReceiver` inspects newly installed packages (`ACTION_PACKAGE_ADDED`, skipping app updates where `EXTRA_REPLACING == true`) against bundled indicators and high-risk combos.
   *Android 8+ note:* Android 8+ restricts implicit manifest-declared `ACTION_PACKAGE_ADDED` delivery while an app process is stopped. `MainActivity` also registers the receiver dynamically while active, and `ScheduledScanWorker` covers periodic background checks.
3. **One-Tap Local PDF Export**
   Generates a printable local PDF scan summary with Android's built-in `PdfDocument` (zero external PDF libraries, zero network calls) and shares/saves via `FileProvider` without `WRITE_EXTERNAL_STORAGE`.

## Build Flavors & Permissions

NullSpy ships in two clean distribution flavors:

- **`offline` (GitHub / sideload APK):** ZERO Google Play Billing dependency, ZERO `INTERNET` permission, ZERO `com.android.vending.BILLING` permission.
- **`play` (Google Play Store build):** Adds `com.android.billingclient:billing-ktx` (`com.android.vending.BILLING`) for optional Pro unlock while keeping `android.permission.INTERNET` explicitly removed (`tools:node="remove"`) so core scanning remains 100% offline.

Declared and merged permissions:
- `android.permission.QUERY_ALL_PACKAGES` — required on Android 11+ to inspect installed apps locally.
- `android.permission.POST_NOTIFICATIONS` — Android 13+ runtime permission, requested only when the user enables Pro scheduled scans or new-install alerts.
- `android.permission.WAKE_LOCK`, `android.permission.RECEIVE_BOOT_COMPLETED`, `android.permission.FOREGROUND_SERVICE`, `android.permission.ACCESS_NETWORK_STATE` — merged by `androidx.work:work-runtime-ktx` for WorkManager scheduling across reboots (our worker uses `NetworkType.NOT_REQUIRED` and makes zero network requests).
- `com.android.vending.BILLING` — `play` flavor only, for Google Play Billing Pro unlock.
- **No `INTERNET` permission** in either flavor.

- **Authorised personal defence:** Designed for checking your own Android device.
- **Privacy policy:** https://solwhalelabs.com/privacy/#phone-scanner

## Building & Testing

Requirements: JDK 17+, Android SDK 35, Gradle 8.10.2.

```bash
gradle testOfflineDebugUnitTest testPlayDebugUnitTest
gradle assembleOfflineDebug assemblePlayDebug
gradle assembleOfflineRelease assemblePlayRelease
gradle :app:bundlePlayRelease
```

Debug APKs are signed with the standard Android debug key for direct sideload installation. Release APKs and App Bundles are built unsigned unless the `PLAY_*` signing environment variables are set locally.
