# Independent Static Security Audit Report — Ratherbee

---

## 1. Document Control & Executive Summary

| Field | Value |
|---|---|
| **Application Name** | Ratherbee (Ratherbee Mock GPS Location) |
| **Application ID** | `com.fortbubble.ratherbee` |
| **Kotlin Package / Namespace** | `com.codie.ratherbee` |
| **Version** | `1.0.19` (`versionCode: 10019`) |
| **Git Commit SHA** | `c721e4437703330faf08e83c985f16e9d3441be3` (clean working tree) |
| **Build Variants Inspected** | `playRelease` (`app-play-release.apk`, `app-play-release.aab`) and `sideloadRelease` (`app-sideload-release.apk`) |
| **Audit Date** | 18 December 2026 |
| **Standards Referenced** | OWASP MASVS v2.1, OWASP MASTG, CWE, CVSS v3.1 |
| **Audit Scope** | Static source code, XML resources, Gradle configuration, APK binary/manifest inspection |

### Security Posture Verdict

**Overall Posture: Moderate Risk (Strong Play Flavour Baseline; High-Severity Gaps Isolated to `sideload` Self-Updater)**

Ratherbee demonstrates a clean, minimal architecture with zero third-party advertising, analytics, or telemetry SDKs, no user accounts or backend credential stores, non-exported core components (`MainActivity`, `MockLocationService`), `RECEIVER_NOT_EXPORTED` local broadcasts, and `android:allowBackup="false"`. All `High`-severity findings (`RB-01`, `RB-02`) are strictly isolated to the `sideload` flavour's self-update mechanism (`UpdateChecker.kt`) and do not exist in the `play` flavour, which replaces the updater with a no-op stub and omits `REQUEST_INSTALL_PACKAGES` and `FileProvider`. Across both flavours, the primary areas for remediation are bounded input/network stream reading, coordinate validation on third-party geocoder responses, clipboard privacy before external lookup, Android 12+ `dataExtractionRules`, and explicit cleartext disabling for API 26–27.

### Severity Summary

| Severity | Count | Notes |
|---|---:|---|
| **Critical** | 0 | None identified |
| **High** | 2 | Both isolated to `sideload` flavour (`RB-01`, `RB-02`) |
| **Medium** | 6 | Unbounded reads, Photon coordinate validation, clipboard leak, FGS exception guard |
| **Low** | 11 | XXE hardening, Binder DoS, API 26–27 cleartext, `dataExtractionRules`, log/crash hygiene, build signing |
| **Info** | 3 | Synchronisation hygiene, bookmark length cap, deprecated `checkOpNoThrow` |
| **Total** | **22** | All findings verified against source at commit `c721e4437703330faf08e83c985f16e9d3441be3` |

### Top 3 Takeaways

1. **The `play` flavour has no Critical or High findings, whereas the `sideload` self-updater requires cryptographic verification:** In `sideload` builds, `UpdateChecker.kt` downloads an APK from a URL in `latest.json` without validating the URL scheme (`https://`), host allowlist, or HTTP redirects (`RB-02`), and hands `cacheDir/update.apk` to the system installer without verifying a SHA-256 checksum, package name, or signing certificate (`RB-01`).
2. **Input bounds and error handling need tightening at external boundaries:** Unbounded `readText()`/`copyTo()` calls on GPX file imports (`RB-03`), Photon geocoder responses (`RB-05`), and sideload update downloads (`RB-04`), as well as missing `isFinite()`/range checks on Photon JSON coordinates (`RB-06`) and unguarded `startForegroundService()` in `JoystickOverlay` (`RB-08`), expose the app to main-thread ANRs or crashes on malformed or oversized inputs.
3. **Privacy and platform-hardening gaps on newer/older Android versions are straightforward to close:** Pasting non-coordinate clipboard text into "Paste Coords" immediately sends the raw clipboard string to `photon.komoot.io` (`RB-07`), `android:dataExtractionRules` is missing for Android 12+ device-to-device transfers (`RB-12`), and `android:usesCleartextTraffic="false"` should be set explicitly to protect Android 8.0–8.1 (`minSdk 26`) devices (`RB-11`).

---

## 2. Scope & Methodology

### Reference Standards
- **OWASP MASVS v2.1** (`STORAGE`, `CRYPTO`, `AUTH`, `NETWORK`, `PLATFORM`, `CODE`, `RESILIENCE`, `PRIVACY`) and **OWASP MASTG** test identifiers.
- **OWASP Secure Agent Playbook** (`mobile-code-review` systematic control-group review).
- **CWE** (Common Weakness Enumeration) and **CVSS v3.1** base scoring.

### Tooling & Coverage

| Tool | Version | Target | Exit Code | Status & Coverage |
|---|---|---|---:|---|
| **Gitleaks** | `8.30.1` | Full git history (9 commits, ~236 KB) | `0` | Executed; 0 secrets/leaks detected (`security-audit/artifacts/gitleaks.json`). |
| **apksigner** | `0.9` (SDK Build-Tools `36.0.0`) | `app-play-release.apk`, `app-sideload-release.apk` | `0` | Executed; verified APK Signature Scheme v2, RSA-2048 cert (`apk-inspection.txt`). |
| **apktool** | `3.0.3` | `app-play-release.apk`, `app-sideload-release.apk` | `0` | Executed; unpacked manifests, resources, and `libmaplibre.so` (`apktool-*-release/`). |
| **jadx** | `1.5.4` | `app-play-release.apk`, `app-sideload-release.apk` | `1` | Executed; decompiled DEX bytecode (exit `1` due to minor library decompilation warnings). |
| **readelf** (GNU Binutils) | System | `lib/arm64-v8a/libmaplibre.so` | `0` | Executed; verified `DYN` (PIE), `GNU_RELRO`, `BIND_NOW`, `GNU_STACK`. |
| **Gradle Lint** (AGP `8.7.2`) | Pre-existing (`playRelease`, `sideloadRelease`) | `android/` | N/A | `./gradlew` blocked in read-only sandbox (`~/.gradle` lockfile); analysed existing `lint-results-playRelease.*` and `lint-results-sideloadRelease.*` copied to `artifacts/`. |
| **MobSF / mobsfscan** | Unavailable | — | — | Docker daemon unavailable in sandbox (`DOCKER_UNAVAILABLE`) and `mobsfscan` not installed; compensated with `apktool`, `jadx`, `apksigner`, and full manual MASVS review. |
| **Semgrep** | Unavailable | — | — | `semgrep` binary not installed in environment; compensated with full manual Kotlin/XML static analysis across all 19 Kotlin files and manifests. |
| **Trivy** | Unavailable | — | — | `trivy` binary not installed in environment; dependency versions in `android/app/build.gradle.kts` and Gradle Lint `GradleDependency` warnings reviewed manually. |

### Static-Analysis Boundaries
This audit is strictly static. No live network endpoints (`basemaps.cartocdn.com`, `photon.komoot.io`, `the-rig.tail4e704b.ts.net`), emulators, or physical Android devices were probed or executed. Controls that depend on runtime OS enforcement, server TLS/feed behaviour, or device state are explicitly marked **Requires Dynamic Testing**.

---

## 3. Automated Scanner Results Summary

- **Gitleaks (`8.30.1`):** Scanned all 9 commits in git history (~236.01 KB). **Result:** 0 leaks found. Confirmed no hardcoded API keys, private keys, or keystore passwords in git history (`android/keystore.properties` and `*.keystore`/`*.jks` are properly excluded in `.gitignore`).
- **Gradle Lint (`playRelease` & `sideloadRelease`):** 0 errors; 114 warnings (`playRelease`) and 113 warnings (`sideloadRelease`). Most warnings are non-security (`HardcodedText`, `SetTextI18n`, `Overdraw`, `UnusedResources`). **Confirmed security-relevant warnings:**
  - `Security | DataExtractionRules` (1x): Missing `android:dataExtractionRules` for Android 12+ (`RB-12`).
  - `Correctness | GradleDependency` (3x): Outdated AndroidX/Material versions (`core-ktx:1.15.0`, `appcompat:1.7.0`, `material:1.12.0`).
- **APK Binary & Manifest Inspection (`apksigner`, `apktool`, `jadx`, `readelf`):**
  - **Signing:** Both `app-play-release.apk` and `app-sideload-release.apk` verify with **APK Signature Scheme v2** (`v1: false`, `v2: true`, `v3: false`), single RSA-2048 signer (`CN=Codie Tomlinson, OU=Dev, O=Codie, L=Perth, ST=WA, C=AU`, cert SHA-256 `be5156cf...313f`).
  - **Flavour Manifest Diff:** `diff -u` between unpacked `play` and `sideload` manifests confirms `sideload` adds only `<uses-permission android:name="android.permission.REQUEST_INSTALL_PACKAGES"/>` and non-exported `androidx.core.content.FileProvider` (`com.fortbubble.ratherbee.fileprovider`), while `play` omits both.
  - **Native Libraries:** `libmaplibre.so` (`arm64-v8a`, `armeabi-v7a`, `x86`, `x86_64`) is compiled as a position-independent shared object (`DYN`) with `GNU_RELRO` and `BIND_NOW` (Full RELRO).
- **Unavailable Scanners (MobSF/Docker, Semgrep, Trivy):** Documented as environment gaps; full manual source review covered 100% of Kotlin/XML files in `android/app/src/`.

---

## 4. OWASP MASVS v2.1 Compliance Matrix

| MASVS Control Group | Status | Referenced MASTG IDs | Evidence & Rationale |
|---|---|---|---|
| **MASVS-STORAGE** | **Partial** | `MASTG-TEST-0204`, `MASTG-TEST-0205` | `MODE_PRIVATE` prefs and internal `filesDir` used; `allowBackup="false"` set. However, `android:dataExtractionRules` is missing for API 31+ (`RB-12`) and `AppLog` records exact coordinates and stack traces (`RB-13`). |
| **MASVS-CRYPTO** | **N/A** (with `RB-01` under `CODE-4`) | — | App stores no secrets/credentials and performs no custom cryptography. Note: `sideload` updater lacks APK digest/signature verification (`RB-01`). |
| **MASVS-AUTH** | **N/A** | — | No user accounts, login, session tokens, or biometric authentication exist. |
| **MASVS-NETWORK** | **Partial** (`Fail` in `sideload` `RB-02`) | `MASTG-TEST-0020`, `MASTG-TEST-0237` | CARTO, Photon, and `UPDATE_FEED_URL` use `https://` with platform TLS verification. However, `sideload` `apkUrl` lacks `https://`/host validation and redirect restriction (`RB-02`), and missing `usesCleartextTraffic="false"` permits cleartext on API 26–27 (`RB-11`). Live TLS/redirects **Requires Dynamic Testing**. |
| **MASVS-PLATFORM** | **Partial** | `MASTG-TEST-0008`, `MASTG-TEST-0024`, `MASTG-TEST-0238` | `MainActivity` and `MockLocationService` are `exported="false"`; broadcasts use `RECEIVER_NOT_EXPORTED` + `setPackage`; `PendingIntent`s use `FLAG_IMMUTABLE`. Gaps: clipboard auto-submit (`RB-07`), unbounded Binder `DoubleArray` (`RB-10`), broad `FileProvider` `path="."` (`RB-17`). |
| **MASVS-CODE** | **Partial** (`Fail` in `sideload` `RB-01`) | `MASTG-TEST-0026`, `MASTG-TEST-0038`, `MASTG-TEST-0039`, `MASTG-TEST-0041`, `MASTG-TEST-0046`, `MASTG-TEST-0213`, `MASTG-TEST-0225` | R8 minification/shrinking enabled in release; `GpxParser` validates `-90..90`/`-180..180`. Gaps: missing APK signature/hash check (`RB-01`), unbounded reads (`RB-03`, `RB-04`, `RB-05`), unvalidated Photon JSON coords (`RB-06`), unguarded `startForegroundService` (`RB-08`), XXE hardening (`RB-09`), uncaught JSON/service exceptions (`RB-14`, `RB-15`, `RB-16`). |
| **MASVS-RESILIENCE** | **Partial** | `MASTG-TEST-0039` | Release builds enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) and sign with APK Signature Scheme v2. However, `build.gradle.kts` silently produces unsigned release builds if `keystore.properties` is absent (`RB-19`), and APK v3 key rotation is not enabled. |
| **MASVS-PRIVACY** | **Partial** | `MASTG-TEST-0234`, `MASTG-TEST-0205` | Zero analytics/ad SDKs; privacy policy (`docs/privacy.html`) discloses CARTO and Photon. Gaps: unvalidated clipboard text sent to Photon on tap (`RB-07`), diagnostic log exports exact mocked coordinates without notice (`RB-13`). |

---

## 5. Detailed Findings

### High Severity

#### RB-01: Downloaded APK Installed Without Cryptographic Hash, Package Name, or Signing Certificate Verification (`sideload` only)
- **Severity & CVSS v3.1:** **High** — `7.8` (`CVSS:3.1/AV:N/AC:H/PR:N/UI:R/S:C/C:H/I:H/A:H`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0039`
- **CWE:** `CWE-494` (Download of Code Without Integrity Check)
- **Location:** `android/app/src/sideload/java/com/codie/ratherbee/updater/UpdateChecker.kt:95-105`
- **Technical Description:** In the `sideload` flavour, `UpdateChecker.downloadAndInstall()` streams the HTTP response body from `apkUrl` directly into `File(activity.cacheDir, "update.apk")` and immediately launches `Intent(Intent.ACTION_VIEW)` with `application/vnd.android.package-archive` via `FileProvider`. No SHA-256 digest check is performed against the update feed, and `PackageManager.getPackageArchiveInfo()` is never called to verify that the downloaded APK's `packageName` matches `activity.packageName` or that its signing certificate matches the currently installed application.
- **Risk / Impact:** If the update feed or download host is compromised, an attacker can serve an APK with an arbitrary `applicationId` or a differently signed payload; Android's package installer will prompt the user to install an unrelated or malicious application.
- **Remediation:** Verify the downloaded APK's SHA-256 checksum before launching the installer, and use `PackageManager.getPackageArchiveInfo()` (with `PackageManager.GET_SIGNING_CERTIFICATES`) to confirm that `packageName == activity.packageName` and that the archive's signing certificate digest matches the running app's signing certificate.

#### RB-02: Unvalidated `apkUrl` Scheme/Host and Unrestricted HTTP Redirects in Sideload Updater (`sideload` only)
- **Severity & CVSS v3.1:** **High** — `7.5` (`CVSS:3.1/AV:N/AC:H/PR:N/UI:N/S:U/C:H/I:H/A:H`)
- **OWASP MASVS / MASTG:** `MASVS-NETWORK-1` / `MASTG-TEST-0020`
- **CWE:** `CWE-319` (Cleartext Transmission of Sensitive Information) / `CWE-601`
- **Location:** `android/app/src/sideload/java/com/codie/ratherbee/updater/UpdateChecker.kt:40-41, 90-93`
- **Technical Description:** `UpdateChecker.checkBeforeLaunch()` reads `url` from `latest.json` with only `apkUrl.isEmpty()` validation. `downloadAndInstall()` then passes `apkUrl` to `URL(apkUrl).openConnection() as HttpURLConnection` without verifying `https://` or an allowlisted hostname, and leaves `instanceFollowRedirects` at its default (`true`). On Android 8.0–8.1 (`minSdk = 26`), cleartext HTTP is permitted by default (`RB-11`).
- **Risk / Impact:** A manipulated feed response or HTTP redirect can direct the updater to fetch an APK from an untrusted third-party host or over unencrypted `http://` on API 26–27 devices, enabling man-in-the-middle substitution.
- **Remediation:** Parse `apkUrl` with `java.net.URI`/`android.net.Uri`, require `scheme.equals("https", ignoreCase = true)` and a host matching an explicit allowlist (e.g., `the-rig.tail4e704b.ts.net`), and set `instanceFollowRedirects = false` (or re-validate every redirect `Location` against the same allowlist).

---

### Medium Severity

#### RB-03: Unbounded GPX Document Read on Main Thread Allows OOM/ANR via Oversized Files
- **Severity & CVSS v3.1:** **Medium** — `5.5` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:N/I:N/A:H`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0026`
- **CWE:** `CWE-400` (Uncontrolled Resource Consumption)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/MainActivity.kt:88-95, 153`
- **Technical Description:** `importGpxLauncher` invokes `ActivityResultContracts.OpenDocument()` with `arrayOf("*/*")` and reads the entire `InputStream` into memory on the main UI thread via `bufferedReader().use { it.readText() }` with no file-size check, before passing the full string to `GpxParser.parse()` (which builds an in-memory DOM tree).
- **Risk / Impact:** Selecting a large file or receiving an oversized stream from a `DocumentsProvider` blocks the main thread (ANR) and can trigger an `OutOfMemoryError` crash.
- **Remediation:** Restrict MIME types where practical (e.g., `application/gpx+xml`, `application/xml`, `text/xml`, `application/octet-stream`), query `OpenableColumns.SIZE` and enforce a strict byte limit (e.g., 5–10 MB) while streaming, and move I/O and XML parsing to `Dispatchers.IO`.

#### RB-04: Unbounded HTTP Response Read and APK Download Stream Copy (`sideload` only)
- **Severity & CVSS v3.1:** **Medium** — `5.3` (`CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:N/I:N/A:H`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0039`
- **CWE:** `CWE-400` (Uncontrolled Resource Consumption)
- **Location:** `android/app/src/sideload/java/com/codie/ratherbee/updater/UpdateChecker.kt:37, 95-96`
- **Technical Description:** `checkBeforeLaunch()` calls `conn.inputStream.bufferedReader().use { it.readText() }` without a byte cap, and `downloadAndInstall()` copies `conn.inputStream` to `cacheDir/update.apk` via `input.copyTo(it)` without checking `Content-Length` or enforcing a maximum size.
- **Risk / Impact:** A malfunctioning or compromised update endpoint can exhaust heap memory during JSON parsing or fill internal app cache storage during APK download.
- **Remediation:** Enforce a small byte cap on the JSON feed (e.g., 64 KB) and a maximum APK size (e.g., 100 MB) using a bounded stream reader, deleting partial `update.apk` files on failure.

#### RB-05: Unbounded HTTP Response Read in `PhotonGeocoder.search`
- **Severity & CVSS v3.1:** **Medium** — `5.3` (`CVSS:3.1/AV:N/AC:L/PR:N/UI:N/S:U/C:N/I:N/A:H`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0213`
- **CWE:** `CWE-400` (Uncontrolled Resource Consumption)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/search/PhotonGeocoder.kt:38`
- **Technical Description:** `PhotonGeocoder.search()` reads the entire HTTP response into memory using `conn.inputStream.bufferedReader().use { it.readText() }` with no byte limit. `readTimeout = 5000` bounds individual socket reads, not total payload size.
- **Risk / Impact:** An unexpectedly large or slow-drip response from the upstream geocoder or an intermediary can exhaust heap memory (`OutOfMemoryError`).
- **Remediation:** Read `conn.inputStream` through a bounded byte reader (e.g., capped at 512 KB) and abort if exceeded.

#### RB-06: Missing Coordinate Bounds and Finiteness Validation on Photon API JSON Results
- **Severity & CVSS v3.1:** **Medium** — `4.3` (`CVSS:3.1/AV:N/AC:L/PR:N/UI:R/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0213`
- **CWE:** `CWE-20` (Improper Input Validation)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/search/PhotonGeocoder.kt:44-45, 52`; `android/app/src/main/java/com/codie/ratherbee/MainActivity.kt:413-414`; `android/app/src/main/java/com/codie/ratherbee/map/MapLibreBackend.kt:148`
- **Technical Description:** Unlike the direct `"lat, lng"` branch (`PhotonGeocoder.kt:24`), the Photon JSON branch extracts `lng = coords.getDouble(0)` and `lat = coords.getDouble(1)` without checking `isFinite()` or `-90.0..90.0` / `-180.0..180.0`. `MainActivity.runSearch()` passes the result directly to `mapBackend.moveTo(first.point)` on `Dispatchers.Main` outside `runCatching`.
- **Risk / Impact:** Out-of-range or `NaN`/`Infinity` coordinates in a Photon response can cause MapLibre's `LatLng` constructor in `moveTo()` to throw an uncaught `IllegalArgumentException` on the main thread, crashing the app.
- **Remediation:** Validate `lat.isFinite() && lng.isFinite() && lat in -90.0..90.0 && lng in -180.0..180.0` in `PhotonGeocoder.search()` before constructing `SearchResult`.

#### RB-07: Clipboard Paste Auto-Submits Unvalidated Clipboard Contents to External Photon Geocoder
- **Severity & CVSS v3.1:** **Medium** — `4.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:L/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-PLATFORM-1`, `MASVS-PRIVACY-1` / `MASTG-TEST-0238`, `MASTG-TEST-0234`
- **CWE:** `CWE-200` (Exposure of Sensitive Information to an Unauthorised Actor)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/MainActivity.kt:383-393, 402-406`; `android/app/src/main/java/com/codie/ratherbee/search/PhotonGeocoder.kt:15-30`
- **Technical Description:** `pasteCoordsIntoSearch()` reads `cm.primaryClip?.getItemAt(0)?.coerceToText(this)` without checking `itemCount > 0` or catching `SecurityException`, sets `searchInput`, and immediately calls `runSearch()`. If the clipboard text does not match `"lat, lng"`, `PhotonGeocoder.search()` falls through to the HTTP branch and sends the raw clipboard text as `q=` to `https://photon.komoot.io/api/`.
- **Risk / Impact:** Tapping "Paste Coords" while sensitive non-coordinate text (e.g., passwords, tokens, URLs, private messages) is on the clipboard transmits that text to a third-party server without confirmation; an empty `ClipData` or URI permission error can also crash the activity.
- **Remediation:** Guard `getItemAt(0)` with `itemCount > 0` and `runCatching`, and only auto-submit `runSearch()` when the pasted text parses locally as a valid `"lat, lng"` pair (otherwise populate `searchInput` and let the user review and submit manually).

#### RB-08: Unguarded `startForegroundService()` in `JoystickOverlay.nudgeVector()` Risks FGS Crash
- **Severity & CVSS v3.1:** **Medium** — `4.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0038`
- **CWE:** `CWE-755` (Improper Handling of Exceptional Conditions)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/ui/JoystickOverlay.kt:234-256`
- **Technical Description:** Unlike `WindowManager` calls in the same class, `ContextCompat.startForegroundService(appCtx, intent)` at line 255 is not wrapped in `runCatching` and does not re-verify that location/mock-location permissions remain granted when `MockLocationService` is stopped.
- **Risk / Impact:** On Android 12+ (`targetSdk = 36`), if permissions were revoked or background foreground-service start is restricted while the floating overlay is open, nudging the joystick can throw `ForegroundServiceStartNotAllowedException` or `SecurityException` and crash the app.
- **Remediation:** Wrap `ContextCompat.startForegroundService(appCtx, intent)` in `runCatching` (hiding the overlay and notifying the user on failure) and verify prerequisites before starting the service.

---

### Low Severity

#### RB-09: `DocumentBuilderFactory` Instantiated Without XXE, DOCTYPE, or Secure-Processing Hardening
- **Severity & CVSS v3.1:** **Low** — `3.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0026`
- **CWE:** `CWE-611` (Improper Restriction of XML External Entity Reference)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/data/GpxParser.kt:12-15`
- **Technical Description:** `GpxParser.parse()` calls `DocumentBuilderFactory.newInstance()` with only `isNamespaceAware = false`, omitting `XMLConstants.FEATURE_SECURE_PROCESSING`, `disallow-doctype-decl`, `external-general-entities`, `external-parameter-entities`, and `isExpandEntityReferences = false`. While Android's Expat-backed DOM parser disables external entity fetching by default, internal entity expansion and JVM unit-test environments remain unhardened.
- **Risk / Impact:** A crafted GPX/XML file with nested internal entities can cause excessive CPU/memory consumption during DOM parsing.
- **Remediation:** Replace DOM parsing with Android's streaming `XmlPullParser` (which does not process `DOCTYPE` or entities), or explicitly set `FEATURE_SECURE_PROCESSING`, `disallow-doctype-decl`, and `isExpandEntityReferences = false`.

#### RB-10: Unbounded GPX Waypoint Count Passed via Binder `Intent` Extras Risks `TransactionTooLargeException`
- **Severity & CVSS v3.1:** **Low** — `3.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-PLATFORM-1` / `MASTG-TEST-0008`
- **CWE:** `CWE-400` (Uncontrolled Resource Consumption)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/ui/RouteSheet.kt:117-127`; `android/app/src/main/java/com/codie/ratherbee/MainActivity.kt:140-148`
- **Technical Description:** `GpxParser.parse()` and `RouteSheet.loadGpxXml()` impose no maximum waypoint count, and `MainActivity` passes all coordinates as `DoubleArray` `Intent` extras (`EXTRA_LATS`, `EXTRA_LNGS`) to `startForegroundService()`.
- **Risk / Impact:** A GPX track with tens of thousands of points (e.g., >60,000) exceeds Android's 1 MB Binder transaction limit, throwing `TransactionTooLargeException`.
- **Remediation:** Cap or downsample imported waypoints (e.g., max 5,000 points) or persist large routes to app-private storage and pass a file path/key in the `Intent`.

#### RB-11: Missing `usesCleartextTraffic="false"` / `networkSecurityConfig` Permits Cleartext HTTP on API 26–27
- **Severity & CVSS v3.1:** **Low** — `3.1` (`CVSS:3.1/AV:N/AC:H/PR:N/UI:N/S:U/C:L/I:N/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-NETWORK-1` / `MASTG-TEST-0020`, `MASTG-TEST-0237`
- **CWE:** `CWE-319` (Cleartext Transmission of Sensitive Information)
- **Location:** `android/app/src/main/AndroidManifest.xml:32-39`; `android/app/build.gradle.kts:33-34`
- **Technical Description:** `AndroidManifest.xml` omits `android:usesCleartextTraffic="false"` and `android:networkSecurityConfig`. Although `targetSdk = 36` blocks cleartext by default on Android 9+ (API 28+), `minSdk = 26` means Android 8.0–8.1 devices permit cleartext HTTP by default.
- **Risk / Impact:** On API 26–27 devices, any HTTP redirect or cleartext sub-resource URL (e.g., inside a remote MapLibre style JSON) is transmitted unencrypted.
- **Remediation:** Add `android:usesCleartextTraffic="false"` to `<application>` and define `res/xml/network_security_config.xml` with `<base-config cleartextTrafficPermitted="false" />`.

#### RB-12: Missing `android:dataExtractionRules` Permits Device-to-Device Migration of Bookmarks and Logs on Android 12+
- **Severity & CVSS v3.1:** **Low** — `2.4` (`CVSS:3.1/AV:P/AC:L/PR:N/UI:N/S:U/C:L/I:N/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-STORAGE-2` / `MASTG-TEST-0204`
- **CWE:** `CWE-530` (Exposure of Backup File to an Unauthorised Control Sphere)
- **Location:** `android/app/src/main/AndroidManifest.xml:32-39`; `docs/privacy.html:24-25`
- **Technical Description:** `android:allowBackup="false"` disables cloud Auto Backup on API <= 30, but Android 12+ (API 31+, `targetSdk = 36`) requires `android:dataExtractionRules` to exclude app data from device-to-device (D2D) transfers. Flagged by Gradle Lint (`Security | DataExtractionRules`).
- **Risk / Impact:** Saved bookmarks (`ratherbee_bookmarks`), last pinned location (`ratherbee_prefs`), and diagnostic logs (`ratherbee-diagnostics.log`) may be transferred during D2D device migration contrary to `docs/privacy.html`.
- **Remediation:** Add `android:dataExtractionRules="@xml/data_extraction_rules"` (excluding `sharedpref` and `file` domains under both `<cloud-backup>` and `<device-transfer>`) and `android:fullBackupContent="@xml/backup_rules"`.

#### RB-13: Exact Mocked GPS Coordinates and Unredacted Stack Traces Logged and Exported via `ACTION_SEND`
- **Severity & CVSS v3.1:** **Low** — `3.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:R/S:U/C:L/I:N/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-STORAGE-2`, `MASVS-PRIVACY-1` / `MASTG-TEST-0205`
- **CWE:** `CWE-532` (Insertion of Sensitive Information into Log File)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/service/MockLocationService.kt:179`; `android/app/src/main/java/com/codie/ratherbee/data/AppLog.kt:34-41, 60-74`; `android/app/src/main/java/com/codie/ratherbee/ui/PermissionsSheet.kt:105-116`
- **Technical Description:** `MockLocationService.startMocking()` logs exact 5-decimal-place coordinates to `AppLog`, and `AppLog.install()` logs uncaught exception messages and stack traces to `ratherbee-diagnostics.log`. `PermissionsSheet.shareDiagnosticLog()` exports the full log and device metadata via `ACTION_SEND` without redacting coordinates or notifying the user that location history is included, and `docs/privacy.html` does not mention this log.
- **Risk / Impact:** Users sharing diagnostic logs for support inadvertently disclose historical mocked coordinates and crash details to third-party apps.
- **Remediation:** Omit exact coordinates from `AppLog` entries (log only state/mode), provide a clear-log control or preview/confirmation before `ACTION_SEND`, and document the opt-in diagnostic export in `docs/privacy.html`.

#### RB-14: Unhandled `JSONException` in `BookmarkStore.list()` Crashes App on Corrupted Preferences
- **Severity & CVSS v3.1:** **Low** — `3.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:N/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0225`
- **CWE:** `CWE-248` (Uncaught Exception)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/data/BookmarkStore.kt:12-28`
- **Technical Description:** `BookmarkStore.list()` calls `JSONArray(raw)`, `getJSONObject(i)`, `getString(...)`, and `getDouble(...)` without `try/catch` or `runCatching`.
- **Risk / Impact:** Any corrupted or truncated `ratherbee_bookmarks` preference entry throws an uncaught `JSONException`, crashing the app whenever bookmarks are loaded or modified.
- **Remediation:** Wrap `BookmarkStore.list()` parsing in `runCatching`, skip malformed items, and fall back to `emptyList()` on top-level parse failure.

#### RB-15: `RouteStepper` and `MockLocationService` Lack Validation for Non-Positive Speed, `NaN`/`Infinity`, Antipodal Clamping, and `wrapLng` Loop
- **Severity & CVSS v3.1:** **Low** — `2.3` (`CVSS:3.1/AV:L/AC:H/PR:N/UI:N/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0046`
- **CWE:** `CWE-20` (Improper Input Validation)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/service/RouteStepper.kt:12-71`; `android/app/src/main/java/com/codie/ratherbee/service/MockLocationService.kt:140-143, 266-271`
- **Technical Description:** `RouteStepper` does not validate `speedMps.isFinite() && speedMps > 0f`; `haversineMeters()` computes `sqrt(1 - a)` without clamping `a` to `0.0..1.0` (yielding `NaN` for antipodal points due to floating-point rounding); `MockLocationService.wrapLng()` uses `while` loops that hang on `NaN`/`Infinity` or extreme values.
- **Risk / Impact:** Antipodal waypoints or invalid internal parameters can produce `NaN` coordinates or hang the main thread.
- **Remediation:** Validate `speedMps.isFinite() && speedMps > 0f`, clamp `a.coerceIn(0.0, 1.0)` in `haversineMeters()`, validate finite coordinates in `ACTION_START`, and replace `wrapLng()` loops with guarded modular arithmetic.

#### RB-16: `ensureTestProvider` Catches `SecurityException` Only, Leaving `IllegalArgumentException` Unhandled
- **Severity & CVSS v3.1:** **Low** — `2.0` (`CVSS:3.1/AV:L/AC:H/PR:N/UI:N/S:U/C:N/I:N/A:L`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0046`
- **CWE:** `CWE-248` (Uncaught Exception)
- **Location:** `android/app/src/main/java/com/codie/ratherbee/service/MockLocationService.kt:202-230`
- **Technical Description:** `ensureTestProvider()` catches `Throwable` on `removeTestProvider()` (line 206) but only `SecurityException` on `addTestProvider()` / `setTestProviderEnabled()` (line 227), leaving `IllegalArgumentException` unhandled.
- **Risk / Impact:** Device-specific `LocationManager` provider errors crash the foreground service on the main thread.
- **Remediation:** Catch `IllegalArgumentException` (or `RuntimeException`) alongside `SecurityException`, log via `AppLog`, and return `false`.

#### RB-17: `FileProvider` Exposes Entire `cacheDir` via `path="."` (`sideload` only)
- **Severity & CVSS v3.1:** **Low** — `3.3` (`CVSS:3.1/AV:L/AC:L/PR:N/UI:N/S:U/C:L/I:N/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-PLATFORM-1` / `MASTG-TEST-0024`
- **CWE:** `CWE-732` (Incorrect Permission Assignment for Critical Resource)
- **Location:** `android/app/src/sideload/res/xml/file_paths.xml:3`; `android/app/src/sideload/java/com/codie/ratherbee/updater/UpdateChecker.kt:95`
- **Technical Description:** `file_paths.xml` configures `<cache-path name="updates" path="." />`, exposing the entire `cacheDir` rather than a dedicated `updates/` subdirectory.
- **Risk / Impact:** Violates least privilege if sensitive files are ever written to `cacheDir` and a `FileProvider` URI is exposed.
- **Remediation:** Write `update.apk` to `File(activity.cacheDir, "updates/update.apk")` and restrict `file_paths.xml` to `path="updates/"`.

#### RB-18: Raw `Throwable.message` Displayed in `Toast` on Sideload Update Failure (`sideload` only)
- **Severity & CVSS v3.1:** **Low** — `2.6` (`CVSS:3.1/AV:L/AC:H/PR:N/UI:R/S:U/C:L/I:N/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-CODE-2` / `MASTG-TEST-0041`
- **CWE:** `CWE-209` (Generation of Error Message Containing Sensitive Information)
- **Location:** `android/app/src/sideload/java/com/codie/ratherbee/updater/UpdateChecker.kt:106-110`
- **Technical Description:** `downloadAndInstall()` catches `Throwable` and displays `"Update failed: ${t.message}"` in a `Toast`.
- **Risk / Impact:** Exposes internal URLs, hostnames, or local file paths in on-screen error messages.
- **Remediation:** Show a generic user-facing message in the `Toast` and log sanitised details only in debug builds.

#### RB-19: Release Build Silently Falls Back to Unsigned Artifact When `keystore.properties` Is Absent
- **Severity & CVSS v3.1:** **Low** — `3.1` (`CVSS:3.1/AV:N/AC:H/PR:N/UI:R/S:U/C:N/I:L/A:N`)
- **OWASP MASVS / MASTG:** `MASVS-RESILIENCE-3` / `MASTG-TEST-0039`
- **CWE:** `CWE-345` (Insufficient Verification of Data Authenticity)
- **Location:** `android/app/build.gradle.kts:20-25, 39-49, 72-74`
- **Technical Description:** `signingConfig` on `release` is only set inside `if (keystorePropsFile.exists())`. If `android/keystore.properties` is absent, Gradle succeeds and emits an unsigned release APK/AAB.
- **Risk / Impact:** Misconfigured CI or local release builds silently produce unsigned release artefacts.
- **Remediation:** Fail release build configuration when `keystore.properties` or required signing fields are missing (unless an explicit unsigned opt-in property is set).

---

### Informational

#### RB-20: Unsynchronised Concurrent File Access Between `AppLog.log()` and `AppLog.buildReport()`/`clear()`
- **Severity & CVSS v3.1:** **Info** — `0.0`
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0225` | **CWE:** `CWE-362`
- **Location:** `android/app/src/main/java/com/codie/ratherbee/data/AppLog.kt:45-58, 60-74, 76-78`
- **Description & Remediation:** `AppLog.log()` is `@Synchronized`, whereas `buildReport()` and `clear()` are not. Mark `buildReport()` and `clear()` as `@Synchronized` to prevent reading partially truncated log files during rotation.

#### RB-21: Unbounded Bookmark Name Length in `BookmarksSheet` and `BookmarkStore`
- **Severity & CVSS v3.1:** **Info** — `0.0`
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0225` | **CWE:** `CWE-400`
- **Location:** `android/app/src/main/java/com/codie/ratherbee/ui/BookmarksSheet.kt:55-68`; `android/app/src/main/java/com/codie/ratherbee/data/BookmarkStore.kt:30-34`
- **Description & Remediation:** Neither the `EditText` nor `BookmarkStore.add()` limits bookmark name length. Add `InputFilter.LengthFilter(100)` and `singleLine = true`.

#### RB-22: Deprecated `AppOpsManager.checkOpNoThrow()` Used on API 29+ (`targetSdk = 36`)
- **Severity & CVSS v3.1:** **Info** — `0.0`
- **OWASP MASVS / MASTG:** `MASVS-CODE-4` / `MASTG-TEST-0038` | **CWE:** `CWE-477`
- **Location:** `android/app/src/main/java/com/codie/ratherbee/ui/PermissionsSheet.kt:245-258`
- **Description & Remediation:** `isMockLocationEnabled()` suppresses deprecation for `checkOpNoThrow()` across all API levels. Use `unsafeCheckOpNoThrow()` on `Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q`.

---

## 6. Positive Security Controls Observed

1. **Zero Third-Party Tracking, Ad, or Analytics SDKs:** `android/app/build.gradle.kts:92-98` includes only AndroidX (`core-ktx`, `appcompat`), Material, `kotlinx-coroutines-android`, and `maplibre-gl:android-sdk`.
2. **Strict Flavour Isolation (`play` vs `sideload`):** `REQUEST_INSTALL_PACKAGES`, `FileProvider`, and `UpdateChecker` download/install logic exist exclusively in `android/app/src/sideload/`; `play` uses a no-op stub (`ENABLE_SELF_UPDATE = false`).
3. **Minimal Exported Attack Surface:** Only `SplashActivity` (`MAIN`/`LAUNCHER`) is `exported="true"` (`AndroidManifest.xml:41-49`) and it ignores incoming `Intent` data; `MainActivity`, `MockLocationService`, and `sideload` `FileProvider` are all `exported="false"`.
4. **Hardened Local IPC:** `serviceStateReceiver` uses `ContextCompat.RECEIVER_NOT_EXPORTED` (`MainActivity.kt:443-448`), `MockLocationService.broadcastState()` scopes broadcasts via `setPackage(packageName)` (`MockLocationService.kt:275`), and notification `PendingIntent`s use `FLAG_IMMUTABLE` (`MockLocationService.kt:297-304`).
5. **Private Storage & No `android.util.Log`:** `SharedPreferences` use `MODE_PRIVATE`, `allowBackup="false"` is set, and no `android.util.Log` calls exist in `android/app/src/`.
6. **Release Hardening & Clean Git History:** R8 minification and resource shrinking are enabled (`build.gradle.kts:66-67`), APKs are signed with APK Signature Scheme v2 (`RSA-2048`), `libmaplibre.so` has `DYN` (PIE) + `GNU_RELRO` + `BIND_NOW`, and `gitleaks` confirmed 0 leaked secrets across git history.

---

## 7. Limitations & Recommended Dynamic Testing

The following controls could not be verified statically and **Require Dynamic Testing** on physical devices or Android emulators (API 26–27 and API 34–36):

1. **Live Network & TLS Inspection (`mitmproxy` / Burp Suite):** Intercept traffic from MapLibre (`basemaps.cartocdn.com`), Photon (`photon.komoot.io`), and `sideload` `UpdateChecker` (`the-rig.tail4e704b.ts.net`) to confirm all downstream tile/glyph/sprite URLs and redirects use HTTPS with valid TLS 1.2/1.3 certificates.
2. **Android 8.0–8.1 (API 26–27) Cleartext Behaviour:** Verify whether MapLibre style/tile fetches or `sideload` updates trigger any cleartext HTTP requests on API 26–27 before `RB-11` is remediated.
3. **Runtime Storage & D2D Backup Inspection:** Inspect `/data/data/com.fortbubble.ratherbee/` on a rooted/debuggable device and test Android 12+ device-to-device transfer to confirm `dataExtractionRules` (`RB-12`) behaviour.
4. **Runtime Permission Revocation & Service Lifecycle:** Revoke `ACCESS_FINE_LOCATION` or the Developer Options mock-location app setting while `MockLocationService` or `JoystickOverlay` is active on Android 14–16 to verify `ForegroundServiceStartNotAllowedException` / `SecurityException` handling (`RB-08`).
5. **GPX Parser Entity Expansion & Memory Testing:** Test `GpxParser.parse()` on Android API 26–36 with nested internal XML entities (Billion Laughs) and large (>20 MB) documents to measure Expat/DOM behaviour (`RB-03`, `RB-09`).

---

## 8. Appendix: Reproducibility & Artifacts

### Commands Executed
- `gitleaks version` & `gitleaks detect --source /home/codie/code/personal/ratherbee --report-format json --report-path /home/codie/code/personal/ratherbee/security-audit/artifacts/gitleaks.json --exit-code 0` (exit `0`, 9 commits scanned, 0 leaks).
- `/home/codie/Android/Sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs android/app/build/outputs/apk/play/release/app-play-release.apk` (exit `0`).
- `/home/codie/Android/Sdk/build-tools/36.0.0/apksigner verify --verbose --print-certs android/app/build/outputs/apk/sideload/release/app-sideload-release.apk` (exit `0`).
- `apktool d -f -o security-audit/artifacts/apktool-play-release android/app/build/outputs/apk/play/release/app-play-release.apk` (exit `0`).
- `apktool d -f -o security-audit/artifacts/apktool-sideload-release android/app/build/outputs/apk/sideload/release/app-sideload-release.apk` (exit `0`).
- `jadx -d security-audit/artifacts/jadx-play-release android/app/build/outputs/apk/play/release/app-play-release.apk` (exit `1` with minor library warnings).
- `jadx -d security-audit/artifacts/jadx-sideload-release android/app/build/outputs/apk/sideload/release/app-sideload-release.apk` (exit `1` with minor library warnings).
- `diff -u security-audit/artifacts/apktool-play-release/AndroidManifest.xml security-audit/artifacts/apktool-sideload-release/AndroidManifest.xml` (exit `1` due to diff).
- `readelf -h -l -d security-audit/artifacts/apktool-play-release/lib/arm64-v8a/libmaplibre.so` (exit `0`).

### Artifact Index (`security-audit/artifacts/`)
- `gitleaks.json` — Raw Gitleaks JSON scan report.
- `apk-inspection.txt` — `apksigner`, `apktool`, and `jadx` versions, signing certificate details, and exit codes.
- `apk-binary-summary.txt` — Native `.so` inventory, `play` vs `sideload` unpacked manifest diff, and Gradle Lint totals.
- `lint-summary.txt` — Categorised Gradle Lint issue counts and `libmaplibre.so` ELF hardening output.
- `lint-results-playRelease.txt` / `.xml` — Copied Gradle Lint reports for `playRelease`.
- `lint-results-sideloadRelease.txt` / `.xml` — Copied Gradle Lint reports for `sideloadRelease`.
- `apktool-play-release/` & `apktool-sideload-release/` — Unpacked APK manifests, XML resources, and native libraries.
- `jadx-play-release/` & `jadx-sideload-release/` — Decompiled APK Java/Kotlin sources and logs (`jadx-play.log`, `jadx-sideload.log`).
