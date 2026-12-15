# WiFi Sentinel — Cybersecurity Research & Wi-Fi Security Lab

A native, local-first Android application for defensive Wi-Fi education and authorized network assessment. Built with Kotlin, Jetpack Compose, and Material 3. **Minimum Android version: Android 10 (API 29).** No root access, account, cloud backend, paid API, or telemetry is used.

## Implemented sections

1. **Dashboard** — live Android-reported Wi-Fi status, SSID, local IP, gateway, security label, signal, heuristic configuration score, quick actions, and in-memory session audit history.
2. **Wi-Fi Scanner** — requests the platform Wi-Fi scan API and displays available cached access point SSID/BSSID, RSSI, frequency, derived channel, security label, and age. Android scan throttling, incomplete results, permissions, hardware, and Location settings can limit results. A request may be rejected; cached results are labeled as such rather than passed off as a fresh scan.
3. **Network Discovery** — opt-in, explicit authorization confirmation followed by a bounded 20-second Android NSD/mDNS browse of advertised HTTP, printer, Cast, and AirPlay service types. One ordinary `example.com` DNS resolution is available as a user-triggered reachability/latency check. No IP range sweeps, port probing, or connection to discovered services occurs.
4. **Security Audit** — transparent heuristics based on security type exposed by Android. WPS, guest isolation, default router administrator settings, and firmware status are displayed as **unverified**, with router-owner recommendations. No success is claimed for settings the OS does not expose.
5. **Attack Simulator** — seven fictional, animated storyboards (WPA2 handshake, dictionary guessing, brute-force economics, WPS design risks, Evil Twin/rogue AP, deauthentication concepts, social engineering). Simulations use no packet capture, attack traffic, target input, or real credentials.
6. **Password Analyzer** — local length/category/common-pattern estimate, rough entropy estimate, explanations, and a SecureRandom candidate generator. The analyzer is a heuristic, not a crack-time guarantee. It never persists or transmits input. **Do not type a real or reused Wi-Fi password.** Candidate input is cleared when the app backgrounds.
7. **Reports** — on-device private text report plus Android Storage Access Framework PDF and CSV export. Share and export are explicit user actions. Reports can contain network identifiers.
8. **Settings** — permission status, privacy information, and platform/assessment limitations.

## Important Android limitations

- Standard Android APIs do **not** enumerate every local client or expose client MAC addresses. WiFi Sentinel never fabricates an inventory: it displays only access points returned by Android's scan cache and services that voluntarily advertise using local service discovery. AP BSSIDs are not LAN client MAC addresses.
- Wi-Fi scan results, SSID, and BSSID may require runtime location permissions and enabled system Location services, and can still be hidden or throttled by the Android version/device. WiFi Sentinel does not read GPS or location history.
- The connected security type is a platform report, not a cryptographic audit. WPS configuration, router admin defaults, guest isolation, and firmware version are generally not available from the standard client APIs; the app identifies these as unverified.
- Local service discovery is incomplete by design: devices that do not advertise are not visible. It does not prove whether a service is vulnerable or even accessible.
- The score is an educational heuristic, not a certification, vulnerability scan, or penetration test. No Wi-Fi passwords are obtained or tested.

## Privacy and permissions

- No analytics, cloud, accounts, advertising SDK, or remote scanner. No passwords are collected, logged, saved, or sent.
- `ACCESS_FINE_LOCATION` and `ACCESS_COARSE_LOCATION` are requested at runtime because Android restricts Wi-Fi SSID and scan data behind location permission. Android 13+ also requests `NEARBY_WIFI_DEVICES` for Wi-Fi operations. The app does not use location sensors or location history. Location service status may affect Android Wi-Fi data availability.
- `ACCESS_WIFI_STATE` reads platform-provided Wi-Fi information. `ACCESS_NETWORK_STATE` and `INTERNET` are used for active network information and the explicit, single DNS check.
- There is no broad filesystem permission. PDF/CSV files are written only to a destination the user selects with Android's document picker. The private report copy is in the app's internal files directory and disappears when app data is cleared or the app is uninstalled.
- Explicitly copying a generated password places it on Android's clipboard; system clipboard history may be controlled by Android. Use a trusted password manager for long-term storage.

## Open and run in Android Studio

1. Install Android Studio with **JDK 17** and **Android SDK Platform 35**.
2. Open the repository root in Android Studio and let Gradle sync. The project uses Gradle Wrapper 8.11.1, Android Gradle Plugin 8.7.3, Kotlin 2.0.21, Compose, and Material 3.
3. Select an Android 10+ emulator or device and run the `app` configuration.
4. Grant requested permissions if you want Wi-Fi SSID/scan details. Enable the Android Location setting if the OS continues to withhold scan information. Use scanner and discovery buttons only on networks for which you have authorization.

## Test, build, and install

With JDK 17 and SDK Platform 35 installed:

```bash
./gradlew testDebugUnitTest
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Windows: use `gradlew.bat`. Debug application ID: `com.wifisentinel.app.debug`.

To build a release APK:

```bash
./gradlew assembleRelease
```

For a distributable production build, use Android Studio **Build → Generate Signed Bundle / APK… → APK** and sign with your private release key. Do not commit signing keys. Release minification is enabled.

## Project structure

```text
app/src/main/java/com/wifisentinel/app/
  MainActivity.kt                     Compose navigation, screens, permission + SAF exports
  data/AndroidNetworkRepository.kt    Android Wi-Fi, scan, connectivity and NSD adapters
  domain/NetworkModels.kt             security assessment, password entropy heuristic, generator
  domain/NetworkRepository.kt         repository contract
  ui/SentinelViewModel.kt             session state, scanning, report generation
  ui/theme/SentinelTheme.kt           Material 3 dark theme
app/src/test/.../NetworkAssessmentTest.kt
```

All device/network testing must be limited to networks you own or are explicitly authorized to assess.
