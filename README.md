# NullSpy — Offline Android Security & Forensics Suite

NullSpy (by [SolWhale Labs](https://solwhalelabs.com/nullspy/)) is a 100% offline Android spyware, device integrity, and permission forensics suite with **zero `INTERNET` permission**.

## What v1.2.0 Checks (100% On-Device)

1. **Shield (Overview)**
   - Animated monochrome radial scan ring and 2×2 module summary (`Apps`, `Device`, `Network`, `Privacy`).
   - 1-tap offline JSON forensic report export via local `FileProvider` share sheet.
2. **Apps (Spyware & APK Forensics)**
   - **Known Stalkerware & Spyware Indicators:** Exact local match against `app/src/main/assets/stalkerware-indicators.json` (615 Android package IDs from [AssoEchap/stalkerware-indicators](https://github.com/AssoEchap/stalkerware-indicators)).
   - **OEM & Official Store Allowlist:** Recognizes Google Play, Samsung Galaxy Store, Samsung OMC/setup/Smart Switch preinstallers, Xiaomi, Huawei/Honor, OPPO/OnePlus/Realme, Vivo, Amazon Appstore, and system preinstalls so genuine OEM apps are not flagged as sideloaded.
   - **Signing Certificate Inspector:** Computes APK signing SHA-256 fingerprint and flags `CN=Android Debug` signed user apps and expired certificates.
   - **Stealth & Persistence:** Detects hidden launcherless user apps, active Accessibility Services, active Device Admins, active Notification Listeners, boot persistence on sideloads, APK dropper capability (`REQUEST_INSTALL_PACKAGES`), battery optimization bypass, and cleartext HTTP traffic.
   - **App Detail Sheet:** Displays real launcher icon, version, target SDK, installer, exported component count, copyable SHA-256 fingerprint, sensitive permissions, and 1-tap **App Settings** / **Uninstall**.
3. **Device (OS, Tamper, Network & Hijack Forensics)**
   - **OS & Boot Integrity:** SELinux mode, bootloader/debug properties, `test-keys`, security patch age (>90d / >180d), and root/instrumentation artifacts (`su`, Magisk, KernelSU, Frida, Xposed, LSPosed).
   - **Device Hardening:** Screen lock, USB Debugging (ADB), Developer Options, MDM / Device Owner / Profile Owner, and user-installed root CA certificates (`AndroidCAStore`) with Subject CN, Issuer, and expiry.
   - **Network Guard (Offline):** System HTTP proxy, Encrypted DNS mode, and active VPN transport.
   - **Live Hijack Surfaces:** Active Accessibility Services, Notification Listeners, Device Admins, enabled third-party keyboards, default SMS/Dialer apps, and mock location apps.
   - **Carrier Forwarding Helper:** 1-tap dialer launch (`ACTION_DIAL`) for `*#21#` and `*#62#`.
4. **Privacy (Permission Hub & Downloads Sweep)**
   - Grouped user-app counts for Camera, Microphone, Background Location, Location, SMS, Call Logs, Contacts, Accessibility, Notification Access, and Install Unknown Apps with 1-tap jump to Android Settings.
   - Downloads APK sweep for stray `.apk` / `.xapk` installers with SHA-256 fingerprints when accessible under Android scoped storage.

No match does not prove a device is uncompromised.

## Permissions

- `android.permission.QUERY_ALL_PACKAGES` — required on Android 11+ to inspect installed apps locally.
- `android.permission.ACCESS_NETWORK_STATE` — read-only local proxy and VPN transport check (cannot open sockets or send data).
- **Zero `INTERNET` permission:** Explicitly removed in `AndroidManifest.xml`. The app cannot contact any server.

## Building & Testing

Requirements: JDK 17+, Android SDK 35, Gradle 8.10.2.

```bash
gradle testDebugUnitTest
gradle assembleDebug
gradle assembleRelease
gradle :app:bundleRelease
```
