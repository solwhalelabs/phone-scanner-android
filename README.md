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

## Permissions & Privacy

- **Only permission requested:** `android.permission.QUERY_ALL_PACKAGES` — required on Android 11+ to inspect installed apps locally.
- **No `INTERNET` permission:** The app cannot open sockets, upload data, or contact any server.
- **Authorised personal defence:** Designed for checking your own Android device.
- **Privacy policy:** https://solwhalelabs.com/privacy/#phone-scanner

## Building & Testing

Requirements: JDK 17+, Android SDK 35, Gradle 8.10.2.

```bash
gradle testDebugUnitTest
gradle assembleDebug
gradle assembleRelease
gradle :app:bundleRelease
```

Debug APKs are signed with the standard Android debug key for direct sideload installation. Release APKs and App Bundles are built unsigned unless the `PLAY_*` signing environment variables are set locally.
