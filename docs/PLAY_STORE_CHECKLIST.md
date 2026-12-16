# Ratherbee: Play Store Submission Checklist

Audit of `CodieT93/ratherbee` (main), version 1.0.15 (versionCode 10015), 17 Dec 2026.
Play release builds OK, 5/5 unit tests pass, lint warnings only. Not yet tested on a real device.

Status column added 17 Dec 2026: [x] done by Brain, [ ] left for Codie (device/console).

## 1. Blockers (fix before submitting)

- [x] **Target SDK 36.** `android/app/build.gradle.kts` set `targetSdk = 36`. New apps must target API 36.
  - [ ] Test edge-to-edge on device (Android 16 forces it; `activity_main.xml` root uses `fitsSystemWindows`).
  - [x] Check the app isn't locked to portrait: no `screenOrientation` in the manifest and no `setRequestedOrientation` in code. Not locked.
- [ ] **Retake store screenshots.** The current ones in `store-assets/` show an old light UI ("Start mock location", Map and Saved tabs). Take 2 or 3 phone screenshots from the current dark and yellow play build. The icon (512x512) and feature graphic (1024x500) are fine.
- [x] **Fix the live privacy policy** (`CodieT93/ratherbee-privacy`, https://codiet93.github.io/ratherbee-privacy/):
  - [x] Change "OpenFreeMap" to **CARTO** (tiles load from `basemaps.cartocdn.com`, `MapLibreBackend.kt`).
  - [x] Add developer name (Codie Tomlinson) and contact email (codietomlinson101@gmail.com).
  - [x] Mention that CARTO (map tiles) and Photon (`photon.komoot.io`, search) receive the user's IP address and search text.
- [x] **Add an in-app privacy policy link** in the Setup & Permissions sheet (opens the policy URL).
- [ ] **Upload a signed AAB.** `bundlePlayRelease` builds with `android/keystore.properties` (keystore at `~/code/personal/gps-emulator-job/work/clone.keystore`). Confirm it's signed before upload.

## 2. Should-fix

- [x] **16 KB page size:** MapLibre 11.5.2's `libmaplibre.so` is 4 KB aligned (0x1000); 11.8.8 is 16 KB aligned (0x4000). Upgraded `org.maplibre.gl:android-sdk` to 11.8.8. Required for updates from **1 Feb 2027**.
- [x] **Backup vs policy:** set `android:allowBackup="false"` and reworded the policy (saved places excluded from backup).
- [x] **Joystick overlay crash risk:** `wm.addView` in `JoystickOverlay.kt` wrapped in try/catch with a toast if the overlay permission was revoked.
- [x] **Background service start:** foreground service start in `JoystickOverlay.nudge` wrapped in try/catch (Android 12+ background-start refusal shows a toast). Still needs a device test.
- [x] **Package visibility:** `<queries>` entries added for the settings intents so `resolveActivity` in `PermissionsSheet.kt` doesn't return null on Android 11+.
- [ ] Minor lint warnings: custom splash screen, no monochrome launcher icon, legacy icons fill the square. (Skipped, cosmetic.)

## 3. Play Console declarations

- [ ] **Foreground service (App content):** type **Location**.
  - Description: "Keeps feeding the user-selected mock GPS location to the device while mocking is active, started by the user tapping Start Mock, Play Route or the joystick."
  - If deferred or interrupted: "The mock location would stop updating."
  - [ ] Record a short video of tapping Start Mock with the ongoing notification showing, and link it.
- [ ] **Data safety:**
  - Shares: Location (approximate and precise) with third parties. Purpose: App functionality.
  - Collected: none.
  - Encrypted in transit: Yes.
  - No analytics, ads or crash SDKs.
- [ ] **Privacy policy URL:** https://codiet93.github.io/ratherbee-privacy/ (fixed, pushed 17 Dec 2026).
- [ ] **App access:** no login needed. Add review notes: enable Developer Options, then set Ratherbee as the mock location app.
- [ ] **Category:** Tools (or Maps & Navigation).
- [ ] **Content rating questionnaire:** similar apps are rated Everyone.
- [ ] **Ads:** No.
- [ ] **Listing copy:** keep it free of game or cheating claims. The current `listing.txt` is fine (title 27/30, short 70/80, full about 1,092/4,000).

## 4. Account and release steps

- [ ] Developer identity verification complete.
- [ ] If the personal account was created after 13 Nov 2023: run a **closed test with 12+ testers opted in for 14 days in a row** before applying for production.
- [ ] Test the signed play build on a real device: start and stop mock, joystick, route playback, search, bookmarks, permission flow.

## Already fine

- R8 and resource shrinking are on, and the MapLibre keep rules work.
- Play build permissions: INTERNET, FINE and COARSE location, ACCESS_MOCK_LOCATION, FOREGROUND_SERVICE, FOREGROUND_SERVICE_LOCATION, POST_NOTIFICATIONS, SYSTEM_ALERT_WINDOW (plus network and wifi state from libraries).
- Sideload updater, REQUEST_INSTALL_PACKAGES and the FileProvider are only in the sideload build.
- No QUERY_ALL_PACKAGES, no background location, no cleartext traffic, not debuggable.
- The service declares `foregroundServiceType="location"`, and only the launcher activity is exported.