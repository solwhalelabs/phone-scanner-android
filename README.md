# SolWhale Phone Scanner (Android)

100% on-device Android security scanner by **SolWhale Labs**. Built in Kotlin with **zero `INTERNET` permission** and zero telemetry.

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
   Matches installed package names locally against `app/src/main/assets/stalkerware-indicators.json`, attributed to Coalition Against Stalkerware and ESET indicator conventions.
4. **One-Tap Remediation**
   Tap **Open App Info** on any flagged app to open Android System Settings (`ACTION_APPLICATION_DETAILS_SETTINGS`) to inspect permissions, revoke access, or uninstall.

## Permissions & Privacy

- **Only permission requested:** `android.permission.QUERY_ALL_PACKAGES` — required on Android 11+ to inspect installed apps locally.
- **No `INTERNET` permission:** The app cannot open sockets, upload data, or contact any server.
- **Authorised personal defence:** Designed for checking your own Android device.

## Building & Testing

Requirements: JDK 17, Android SDK 35, Gradle 8.10.2.

```bash
gradle testDebugUnitTest
gradle assembleDebug
gradle assembleRelease
```

Debug APKs are signed with the standard Android debug key for direct sideload installation. Release APKs are built unsigned for signing prior to store distribution.
