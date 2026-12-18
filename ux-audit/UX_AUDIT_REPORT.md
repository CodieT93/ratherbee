# Independent UI/UX, User Flow & Accessibility Audit Report — Ratherbee

---

## 1. Document Control & Executive Summary

| Field | Value |
|---|---|
| **Application Name** | Ratherbee (Ratherbee Mock GPS Location) |
| **Application ID / Package** | `com.fortbubble.ratherbee` (Kotlin namespace `com.codie.ratherbee`) |
| **Version** | `1.0.19` (`versionCode: 10019`) |
| **Git Commit SHA** | `9b379867924fc12ca14f13001c93555b448d2743` |
| **Flavours Inspected** | `play` and `sideload` (Kotlin/XML Views) |
| **Audit Date** | 18 December 2026 |
| **Static vs Runtime Coverage** | **100% Static Coverage** (all XML layouts, themes, colours, strings, manifests, and Kotlin UI/service classes); **0% Live Device Coverage** (`adb` unavailable in sandbox; `emulator` and `maestro` not installed — all runtime checks marked **Requires Live Device Verification**) |

### Overall UX & Accessibility Readiness Verdict

Ratherbee presents a clean, focused dark-mode interface (`#0E0E0F` canvas, `#171717` surfaces, `#FACC15` high-contrast accent) with **100% WCAG 2.2 AA text contrast compliance** (`5.96:1` to `17.54:1`) and disciplined `sp`/`dp` unit usage. However, static analysis identified **18 UI/UX and accessibility findings** across both flavours: **1** Severity 4 (usability catastrophe), **7** Severity 3 (major), **7** Severity 2 (minor), and **3** Severity 1 (cosmetic).

### Severity Summary (Nielsen 0–4 Scale)

| Nielsen Severity | Label | Count | Summary |
|---:|---|---:|---|
| **4** | Usability Catastrophe | 1 | `JoystickOverlay` is unreachable via TalkBack/Switch Access (`FLAG_NOT_FOCUSABLE`), uses `32dp` speed buttons, and lacks a11y actions (`UX-01`). |
| **3** | Major Usability Problem | 7 | Touch-only route reordering (`UX-02`), HTTP errors misreported as "No results" (`UX-03`), zero loading/offline feedback (`UX-04`), no in-app Stop Mock when panned (`UX-05`), 250ms Toast spam on joystick (`UX-06`), API 33+ notification denial dead end (`UX-07`), `btnEmptySearch` clipping at 360dp × 1.3x scale (`UX-08`). |
| **2** | Minor Usability Problem | 7 | Dock/permissions text clipping at 1.3x (`UX-09`), chips/links missing `maxLines="1"` (`UX-10`), 7 undersized touch targets `< 48dp` (`UX-11`), non-text outline contrast failures (`UX-12`), route sheet collapse/loss (`UX-13`), unthemed `AlertDialog` (`UX-14`), silent GPX export failure / search disambiguation (`UX-15`), hardcoded XML strings (`UX-16`). |
| **1** | Cosmetic Problem | 3 | Duplicate `app_name` announcements & unlabelled `ProgressBar` (`UX-17`), `statusCard` fragmented TalkBack label & mixed `Toast`/`Snackbar` (`UX-18`). |
| **0** | Not a Usability Problem | 0 | — |

### Top 3 Priorities

1. **Fix `JoystickOverlay` Accessibility & Touch Targets (`UX-01`, `UX-06`):** Remove `FLAG_NOT_FOCUSABLE` blockage or provide an accessible in-app D-pad fallback, enlarge `32dp` speed buttons and `44dp` close button to `>= 48dp`, and debounce the 250ms Toast loop.
2. **Add System Status & Error Recovery Feedback (`UX-03`, `UX-04`, `UX-05`):** Show loading indicators during Photon search, GPX import, and MapLibre tile loading; surface network/HTTP errors distinctly from empty results; and keep an in-app `"Stop"` control accessible when panned >15m away.
3. **Resolve `360dp` × `1.3x` Font-Scale Wrapping & `< 48dp` Targets (`UX-08`, `UX-09`, `UX-10`, `UX-11`):** Add `maxLines="1"` to all chips/links, reduce horizontal padding or enable `autoSizeTextType` on `btnEmptySearch`/`btnEmptyPaste` and the 4-tool dock, and raise all 7 undersized controls to `minHeight="48dp"`.

---

## 2. Scope, Standards & Methodology

### Reference Frameworks
- **Material Design 3 & Android UI Guidelines** (touch targets `>= 48dp`, `sp` text scaling, dialogs, progress indicators).
- **Nielsen's 10 Usability Heuristics** (scored on the 0–4 severity scale).
- **WCAG 2.2 Level AA** (1.1.1 Non-text Content, 1.4.3 Contrast Minimum, 1.4.4 Resize Text, 1.4.11 Non-text Contrast, 2.1.1 Keyboard, 2.5.3 Label in Name, 2.5.7 Dragging Movements, 2.5.8 Target Size Minimum, 4.1.2 Name, Role, Value).

### Tooling & Coverage

| Tool | Version | Status & Exit Code | Scope & Coverage |
|---|---|---|---|
| **Gradle Lint** (`lintPlayRelease`) | AGP `8.7.2` / Gradle `8.10.2` | Executed (`exit 0`) | `0` errors, `110` warnings (`ux-audit/artifacts/lint-results-playRelease.*`, `lint-ux-summary.txt`). |
| **Manual XML & Kotlin Static Audit** | — | Complete | 100% of `res/layout/*.xml`, `res/values/*.xml`, `res/color/*.xml`, `res/drawable/*.xml`, and Kotlin UI/service classes. |
| **Maestro** | Not installed | Pending (**Requires Live Device Verification**) | 5 YAML flows authored under `ux-audit/artifacts/maestro/` for `1.0x` and `1.3x` font-scale runs. |
| **ADB / Emulator / `uiautomator`** | `adb` `37.0.0p1` (`1.0.41`) | Blocked (`exit 1` — `tcp:5037` smartsocket unavailable in sandbox; `emulator` missing) | Live screenshots, `360dp × 1.3x` pixel verification, and accessibility-tree dumps marked **Requires Live Device Verification**. |

### Static vs Live-Device Boundary
All findings in Sections 3–6 are established from exact XML attributes, Kotlin source code, and computed hex luminance ratios. Actual rendered pixel widths on specific OEM fonts, TalkBack focus traversal order at runtime, and live MapLibre/Photon network latency **Require Live Device Verification**.

---

## 3. User Flow Analysis & Friction Map

### Screen, Sheet, Dialog, Overlay & Notification Inventory

| Type | Component | Source & Layout | Trigger / Role |
|---|---|---|---|
| **Activity** | `SplashActivity` | `SplashActivity.kt:11-50`, `activity_splash.xml:1-40` | Launcher entry; runs `UpdateChecker.checkBeforeLaunch` (`sideload`) or 450ms delay (`play`). |
| **Activity** | `MainActivity` | `MainActivity.kt:51-518`, `activity_main.xml:1-315` | MapLibre canvas, crosshair, top search card + status pill, 4-tool dock + primary CTA. |
| **BottomSheetDialog** | `PermissionsSheet` | `PermissionsSheet.kt:25-280`, `sheet_permissions.xml:1-522` | 5-step setup checklist (3 required, 2 optional), progress bar, log share, links. |
| **BottomSheetDialog** | `BookmarksSheet` | `BookmarksSheet.kt:20-113`, `sheet_bookmarks.xml:1-148` | Saved places list, empty state shortcuts, `Save current` button. |
| **BottomSheetDialog** | `RouteSheet` | `RouteSheet.kt:24-214`, `sheet_route.xml:1-239` | Waypoints, `Walk`/`Bike`/`Drive`, `Loop`/`Drift`, drag reorder, GPX import/export, `Play Route`. |
| **AlertDialog** | Save Location Prompt | `BookmarksSheet.kt:55-70` | Unstyled `android.app.AlertDialog` with `EditText` pre-filled with `%.4f, %.4f`. |
| **AlertDialog** | Sideload Update Prompt | `sideload/.../UpdateChecker.kt:63-71` | Update prompt (`"Update"` / `"Later"`). |
| **System Picker** | GPX Open / Create | `MainActivity.kt:88-123` | `OpenDocument("*/*")` and `CreateDocument("application/gpx+xml")`. |
| **Overlay** | `JoystickOverlay` | `JoystickOverlay.kt:30-369` | `TYPE_APPLICATION_OVERLAY` `184dp` pill with draggable header, `140dp` stick, speed row. |
| **Notification** | `MockLocationService` | `MockLocationService.kt:299-330` | Ongoing `IMPORTANCE_LOW` notification (`NOTIF_ID = 2484`) with coords & `"Stop"` action. |

### 5 Core User Journeys (Mermaid Flow Diagram)

```mermaid
flowchart LR
    Splash["SplashActivity"] --> Main["MainActivity (Map)"]
    Main -->|"First run / Setup"| Perms["PermissionsSheet (5 steps -> OS Settings)"]
    Main -->|"Pan or Search -> Start Mock"| Mock["MockLocationService + Notification"]
    Mock -->|"Pan >15m"| Move["CTA: Move Mock Here (No in-app Stop)"]
    Main -->|"Joystick"| Joy["JoystickOverlay (Overlay Perm -> Stick)"]
    Main -->|"Route"| Route["RouteSheet (+ Waypoint collapses sheet -> Play Route)"]
    Main -->|"Saved"| Book["BookmarksSheet (Save Current / Select / Undo)"]
```

### Tap-Count Comparison (Current vs Optimal) & Friction Points

| Journey | Current Taps | Optimal Taps | Primary Friction / Dead Ends |
|---|---:|---:|---|
| **1. First-Run Setup** | 7–10+ | 5–6 | No instructions on unlocking Developer Options (`PermissionsSheet.kt:35`); API 33+ permanent `POST_NOTIFICATIONS` denial dead end (`PermissionsSheet.kt:62-75`). |
| **2. Search & Start/Stop Mock** | 1 (pan) / 3+ (search) | 1–2 | No in-app `"Stop Mock"` when panned >15m away (`MainActivity.kt:344-351`); search auto-picks 1st result with no disambiguation (`MainActivity.kt:443-447`). |
| **3. Floating Joystick Overlay** | 1 (permitted) / 4+ (first run) | 1–3 | Holding stick without active mock/pin fires a `Toast` every 250ms (`JoystickOverlay.kt:236-238`); `lat = 0.0` used for `cosLat` on first nudge from `has_last` (`JoystickOverlay.kt:243`). |
| **4. Route Creation & Playback** | 6+ (2-pt manual) | 3–4 | Sheet collapses on every `+ Waypoint` tap (`RouteSheet.kt:79`); unsaved waypoints lost on rotation/process death (`RouteSheet.kt:34`); dismisses before `ensureMockReady()` (`RouteSheet.kt:98-99`). |
| **5. Saved Places (Bookmarks)** | 3 (save) / 2 (reuse) | 2 / 2 | Unthemed `AlertDialog` without auto-opened keyboard (`BookmarksSheet.kt:55-70`). |

---

## 4. Heuristic & Material Design 3 Evaluation Matrix

| Dimension | Status | Evidence & Notes |
|---|---|---|
| **H1: Visibility of system status** | **Fail** | No loading indicators on Photon search, GPX import, or MapLibre tile load (`UX-04`); stale `"MOCKING"` status when non-looping route finishes (`UX-15`). |
| **H2: Match between system & real world** | **Pass** | Clear domain terms (`Walk`/`Bike`/`Drive`, `GPS drift`, `Start Mock`, `Move Mock Here`). |
| **H3: User control and freedom** | **Fail** | No in-app Stop Mock when panned >15m (`UX-05`); API 33+ notification denial dead end (`UX-07`); Undo Snackbar works well in Bookmarks/Route. |
| **H4: Consistency and standards** | **Partial** | Mixed `Toast`/`Snackbar` in `RouteSheet` (`UX-18`); unthemed `AlertDialog` (`UX-14`); hardcoded XML strings (`UX-16`). |
| **H5: Error prevention** | **Fail** | 250ms `Toast` loop on joystick (`UX-06`); `RouteSheet` dismisses when `ensureMockReady()` fails (`UX-13`). |
| **H6: Recognition rather than recall** | **Partial** | Setup checklist tracks progress (`0 of 5 done`), but Developer Options step lacks "Tap Build number 7 times" hint (`UX-07`). |
| **H7: Flexibility and efficiency of use** | **Partial** | Clipboard paste shortcut is fast; however, collapsing `RouteSheet` on each `+ Waypoint` slows multi-point route creation (`UX-13`). |
| **H8: Aesthetic and minimalist design** | **Pass** | Clean map-first layout with minimal clutter; non-text borders slightly too faint (`UX-12`). |
| **H9: Help users diagnose & recover from errors** | **Fail** | Non-200 HTTP from Photon reported as `"No results found"` (`UX-03`); silent GPX export failure (`UX-15`); blank map when offline (`UX-04`). |
| **H10: Help and documentation** | **Partial** | In-app privacy link and diagnostic log share exist, but no Developer Options unlock instructions (`UX-07`). |
| **MD3: Touch Targets & Components** | **Partial** | 7 controls `< 48dp` (`UX-11`); `JoystickOverlay` `32dp` buttons (`UX-01`). |
| **MD3 / Android: Font Scaling (`1.3x`)** | **Requires Live Device** | Static math flags high clipping risk on `btnEmptySearch`/`btnEmptyPaste` (`UX-08`), 4-tool dock (`UX-09`), and 6 chips/links lacking `maxLines="1"` (`UX-10`). |

---

## 5. Accessibility (WCAG 2.2 AA) Audit Summary

### Colour Contrast Audit (`res/values/colors.xml` & `res/color/segmented_text.xml`)

| Pair | Foreground | Background | Ratio | WCAG 2.2 AA Threshold | Result |
|---|---|---|---:|---:|---|
| Primary text on canvas | `#F4F4F4` (`text_primary`) | `#0E0E0F` (`bg_canvas`) | **17.54:1** | `>= 4.5:1` | **Pass** |
| Primary text on surface | `#F4F4F4` (`text_primary`) | `#171717` (`bg_surface`) | **16.30:1** | `>= 4.5:1` | **Pass** |
| Secondary text on surface | `#A1A1AA` (`text_secondary`) | `#171717` (`bg_surface`) | **7.00:1** | `>= 4.5:1` | **Pass** |
| Secondary text on surface 2 | `#A1A1AA` (`text_secondary`) | `#1F1F1F` (`bg_surface_2`) | **6.43:1** | `>= 4.5:1` | **Pass** |
| Tertiary text on surface 2 | `#D4D4D4` (`text_tertiary`) | `#1F1F1F` (`bg_surface_2`) | **11.12:1** | `>= 4.5:1` | **Pass** |
| On-accent on accent | `#111111` (`on_accent`) | `#FACC15` (`accent`) | **12.33:1** | `>= 4.5:1` | **Pass** |
| Accent on surface | `#FACC15` (`accent`) | `#171717` (`bg_surface`) | **11.71:1** | `>= 4.5:1` | **Pass** |
| Danger on surface | `#F87171` (`danger`) | `#171717` (`bg_surface`) | **6.48:1** | `>= 4.5:1` | **Pass** |
| Success on success tint | `#4ADE80` (`success`) | `#14301F` (`success_tint`) | **8.19:1** | `>= 4.5:1` | **Pass** |
| Card/divider outline on surface | `#2A2A2A` (`outline`) | `#171717` (`bg_surface`) | **1.25:1** | `>= 3.0:1` (1.4.11) | **Fail** |
| Card outline on surface 2 | `#2A2A2A` (`outline`) | `#1F1F1F` (`bg_surface_2`) | **1.15:1** | `>= 3.0:1` (1.4.11) | **Fail** |
| Button border on surface | `#3A3A3A` (`outline_strong`) | `#171717` (`bg_surface`) | **1.58:1** | `>= 3.0:1` (1.4.11) | **Fail** |
| Progress track on surface | `#262626` (`bg_surface_elevated`) | `#171717` (`bg_surface`) | **1.18:1** | `>= 3.0:1` (1.4.11) | **Fail** |

### Touch Target, TalkBack & Font-Scale Summary
- **Touch Targets (`>= 48dp × 48dp`):** 7 interactive controls fail statically (`statusCard` ~30dp, `JoystickOverlay` `32dp` speed buttons & `44dp` close button, `btnShareLog` 44dp, `btnAddWaypoint` 44dp, `speedWalk`/`Bike`/`Drive` 44dp, `btnSaveCurrent` 44dp, `footerFortbubble` ~23dp).
- **TalkBack Labelling:** `JoystickOverlay` (`FLAG_NOT_FOCUSABLE`) and `RouteSheet` drag reordering have no accessibility support (`UX-01`, `UX-02`); `activity_splash.xml` and `sheet_permissions.xml` announce `"Ratherbee, Ratherbee"` twice; `splashProgress` is unlabelled (`UX-17`).
- **`360dp` × `1.3x` Button Wrapping:** 6 chips/links lack `maxLines="1"` (`UX-10`); `btnEmptySearch`/`btnEmptyPaste` (`108dp` text width) and the 4-button dock (`67.5dp` inner width) risk clipping at `1.3x` (`UX-08`, `UX-09`). **Requires Live Device Verification** via Maestro.

---

## 6. Detailed Findings Register (Sorted Severity 4 -> 1)

#### UX-01: `JoystickOverlay` Inaccessible to TalkBack/Switch Access & Undersized Targets
- **Nielsen Severity:** **4** (Usability Catastrophe) | **Effort / Impact:** Medium / High
- **Reference:** WCAG 2.2 AA (2.1.1 Keyboard, 2.5.8 Target Size, 4.1.2 Name/Role/Value); Android Accessibility
- **Affected Flow & Location:** Journey 3 — `ui/JoystickOverlay.kt:76, 128, 200, 263`
- **Evidence:** Window uses `FLAG_NOT_FOCUSABLE`; `closeBtn` is `44dp × 44dp`; speed buttons are `32dp` tall inside `184dp` fixed width; `AnalogStickView` has no `contentDescription` or accessibility actions.
- **User Impact:** Screen-reader and switch-access users cannot focus, move, or dismiss the joystick overlay.
- **Concrete Fix:** Increase speed and close buttons to `>= 48dp`, add `contentDescription`s and directional `AccessibilityAction`s (N/S/E/W step), and provide an in-app accessible D-pad fallback.

#### UX-02: Waypoint Reordering Has No Accessible Alternative to Touch Drag
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / High
- **Reference:** WCAG 2.2 AA (2.1.1 Keyboard, 2.5.7 Dragging Movements)
- **Affected Flow & Location:** Journey 4 — `ui/RouteSheet.kt:46-69`, `res/layout/item_waypoint.xml:1-47`
- **Evidence:** `ItemTouchHelper` handles drag-and-drop only; no visible drag handle or `AccessibilityDelegate` move actions exist.
- **User Impact:** TalkBack and motor-impaired users cannot reorder route waypoints.
- **Concrete Fix:** Add custom `AccessibilityAction`s ("Move up", "Move down") on each waypoint row and a visible drag-handle indicator.

#### UX-03: Non-200 HTTP Responses from Photon Misreported as "No Results Found"
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / High
- **Reference:** Nielsen #9 (Help users recognise, diagnose, and recover from errors)
- **Affected Flow & Location:** Journey 2 — `search/PhotonGeocoder.kt:33`, `MainActivity.kt:449`
- **Evidence:** `if (conn.responseCode != 200) return@withContext emptyList()`, which `MainActivity.runSearch()` renders as `Toast("No results found")`.
- **User Impact:** Rate limits (`429`) or server outages (`503`) mislead users into thinking their location query does not exist.
- **Concrete Fix:** Throw an exception on non-200 HTTP so `runSearch()` displays a network/service error message.

#### UX-04: Missing Loading Indicators & Offline Map Tile Error Handling
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Medium / High
- **Reference:** Nielsen #1 (Visibility of system status); Material Design 3
- **Affected Flow & Location:** Journeys 2 & 4 — `MainActivity.kt:90-114, 434-452`, `map/MapLibreBackend.kt:73-84`
- **Evidence:** No progress indicator during Photon search (up to 10s timeout) or 5 MB GPX import; `MapLibreBackend` has no `OnDidFailLoadingMapListener` or offline banner.
- **User Impact:** Users see a blank `#0E0E0F` canvas when offline or experience unresponsive search/import with no feedback.
- **Concrete Fix:** Add subtle progress indicators for search/GPX import and an offline/retry banner when MapLibre fails to load the style.

#### UX-05: No In-App "Stop Mock" Control When Panned >15m Away
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / High
- **Reference:** Nielsen #3 (User control and freedom)
- **Affected Flow & Location:** Journey 2 — `MainActivity.kt:344-351`
- **Evidence:** When `distance > 15f`, `btnMockToggle` changes from `"Stop Mock"` to `"Move Mock Here"`.
- **User Impact:** Users cannot stop mocking from `MainActivity` without panning back within 15m or using the notification shade.
- **Concrete Fix:** Keep a secondary `"Stop"` button visible (e.g., in `statusCard` or beside `"Move Mock Here"`) whenever `MockLocationService.isRunning` is true.

#### UX-06: 250ms `Toast` Spam & `lat = 0.0` Nudge Bug in `JoystickOverlay`
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / Medium
- **Reference:** Nielsen #5 (Error prevention), #9 (Error recovery)
- **Affected Flow & Location:** Journey 3 — `ui/JoystickOverlay.kt:236-238, 243, 292-304`
- **Evidence:** `tickRunnable` calls `nudgeVector()` every 250ms while held, repeatedly firing `Toast("Tap Start Mock on the map first")`; when `activePoint == null`, `lat` defaults to `0.0` (`cos(0.0) = 1.0`).
- **User Impact:** Queueing repeated Toasts floods the screen; first nudge from `has_last` at high latitudes uses inaccurate longitude scaling.
- **Concrete Fix:** Show the Toast once per `ACTION_DOWN` gesture and read `last_lat` from `prefs` when `activePoint` is null.

#### UX-07: API 33+ Notification Denial Dead End & Missing Developer Options Guidance
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / High
- **Reference:** Nielsen #3 (User control), #10 (Help & documentation)
- **Affected Flow & Location:** Journey 1 — `ui/PermissionsSheet.kt:33-37, 62-75`
- **Evidence:** `stepDevOpts` opens `DEVICE_INFO_SETTINGS` with no "Tap Build number 7 times" hint; API 33+ notification step calls `requestPermissions` even after permanent denial instead of `openNotificationSettings()`.
- **User Impact:** First-time users get stuck trying to enable Developer Options or notifications.
- **Concrete Fix:** Show a brief inline dialog/subtitle explaining Build Number taps, and open `openNotificationSettings()` when `requestPermissions` is permanently denied.

#### UX-08: `btnEmptySearch` / `btnEmptyPaste` Horizontal Clipping Risk at `360dp` × `1.3x` Scale
- **Nielsen Severity:** **3** (Major) | **Effort / Impact:** Low / Medium
- **Reference:** WCAG 2.2 AA (1.4.4 Resize text); Standing Product Constraint
- **Affected Flow & Location:** Journey 5 — `res/layout/sheet_bookmarks.xml:109-137`
- **Evidence:** Equal-weight `OutlinedButton`s (`156dp` each minus `48dp` default M3 horizontal padding = `108dp` text width) with `maxLines="1"` and no `ellipsize` or `autoSizeTextType`.
- **User Impact:** At `1.3x` font scale (`18.2sp`), `"Search a place"` (`~115–125dp`) clips silently.
- **Concrete Fix:** Reduce `paddingHorizontal` to `12dp` and enable `autoSizeTextType="uniform"` (`11sp`–`14sp`) or `ellipsize="end"`.

#### UX-09: Dock Buttons & `PermissionsSheet` Titles Risk Clipping at `360dp` × `1.3x` Scale
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Medium
- **Reference:** WCAG 2.2 AA (1.4.4 Resize text); Standing Product Constraint
- **Affected Flow & Location:** `res/layout/activity_main.xml:177-291`, `res/layout/sheet_permissions.xml:111, 181, 251, 321, 391`
- **Evidence:** 4 dock buttons get `71.5dp` total (`67.5dp` inner) at `11sp` (`14.3sp` at `1.3x`); step titles have `maxLines="1"` without `ellipsize="end"`.
- **User Impact:** Tight horizontal clipping on `"Joystick"`, `"Battery optimisation"`, and `"Allow notifications"` at `1.3x` scale.
- **Concrete Fix:** Add `autoSizeTextType="uniform"` (`9sp`–`11sp`) on dock buttons and `ellipsize="end"` (or `maxLines="2"`) on step titles.

#### UX-10: Six Chips & Footer Links Lack `maxLines="1"`
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Low
- **Reference:** Android UI Guidelines; Standing Product Constraint
- **Affected Flow & Location:** `res/layout/sheet_permissions.xml:125-414, 476-487, 511-518`
- **Evidence:** `chipDevOpts`–`chipNotifications`, `footerFortbubble`, and `footerPrivacy` omit `maxLines="1"` / `singleLine="true"`.
- **User Impact:** Risk of multi-line wrapping on narrow viewports or larger font scales.
- **Concrete Fix:** Add `android:maxLines="1"` and `android:singleLine="true"` to all 7 `TextView`s.

#### UX-11: Seven Interactive Controls Below `48dp × 48dp` Minimum Touch Target
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Medium
- **Reference:** WCAG 2.2 AA (2.5.8 Target Size); Android Accessibility
- **Affected Flow & Location:** `activity_main.xml:86-147` (`statusCard` ~30dp), `sheet_permissions.xml:435, 476` (`btnShareLog` 44dp, `footerFortbubble` ~23dp), `sheet_route.xml:42, 84, 98, 110` (`btnAddWaypoint`, `speedWalk/Bike/Drive` 44dp), `sheet_bookmarks.xml:42` (`btnSaveCurrent` 44dp).
- **Evidence:** Declared `layout_height="44dp"` or `wrap_content` without `minHeight="48dp"`.
- **User Impact:** Harder to tap accurately for users with motor impairments or large fingers.
- **Concrete Fix:** Set `android:minHeight="48dp"` on all 7 controls.

#### UX-12: Non-Text UI Borders & Progress Track Fail WCAG 1.4.11 (`>= 3.0:1`)
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Medium
- **Reference:** WCAG 2.2 AA (1.4.11 Non-text Contrast)
- **Affected Flow & Location:** `res/values/colors.xml:9-11`
- **Evidence:** `outline` (`#2A2A2A`) = `1.15:1`–`1.34:1`, `outline_strong` (`#3A3A3A`) = `1.45:1`–`1.58:1`, `progressBar` track (`#262626`) = `1.18:1`.
- **User Impact:** Low-vision users cannot easily distinguish interactive button borders or progress track bounds.
- **Concrete Fix:** Lighten `outline_strong` and active control borders to `#5A5A60` (`>= 3.0:1` on `#171717`).

#### UX-13: `RouteSheet` Collapse Friction, State Loss & Premature Dismiss
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Medium / Medium
- **Reference:** Nielsen #7 (Flexibility & efficiency), #5 (Error prevention)
- **Affected Flow & Location:** Journey 4 — `ui/RouteSheet.kt:34, 79, 98-99`
- **Evidence:** Sheet collapses on every `+ Waypoint`; `waypoints` list is in-memory only; `dialog.dismiss()` runs even if `ensureMockReady()` fails.
- **User Impact:** Repetitive sheet dragging, lost routes on rotation, and lost context if setup is incomplete.
- **Concrete Fix:** Persist draft waypoints in `SharedPreferences` and dismiss `RouteSheet` only when `onStartRoute` succeeds.

#### UX-14: Unthemed `AlertDialog` & Unpadded `EditText` in `BookmarksSheet`
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Low
- **Reference:** Material Design 3 (Dialogs); WCAG 2.2 AA (4.1.2)
- **Affected Flow & Location:** Journey 5 — `ui/BookmarksSheet.kt:55-70`
- **Evidence:** Uses `android.app.AlertDialog.Builder` with bare `EditText`, no container padding, no `contentDescription`, and no auto-IME.
- **User Impact:** Visual inconsistency and extra tap required to open keyboard.
- **Concrete Fix:** Switch to `MaterialAlertDialogBuilder`, add `24dp` container padding, `contentDescription`, and `SOFT_INPUT_STATE_VISIBLE`.

#### UX-15: Silent GPX Export Failure, No Search Disambiguation & Stale Route-Finished UI
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Low / Medium
- **Reference:** Nielsen #1 (Status visibility), #9 (Error recovery)
- **Affected Flow & Location:** `MainActivity.kt:119-122, 443-447`, `service/MockLocationService.kt:316`
- **Evidence:** `exportGpxLauncher` has no `.onFailure`; `runSearch()` picks `firstOrNull()` silently; non-looping route completion updates notification only.
- **User Impact:** Users don't know if GPX export failed, cannot pick between multiple Photon matches, and see `"MOCKING"` after a route ends.
- **Concrete Fix:** Add `.onFailure` feedback on export, show a brief match picker if >1 Photon result returns, and broadcast `"Route finished"` to `MainActivity`.

#### UX-16: Hardcoded UI Strings in XML Layouts
- **Nielsen Severity:** **2** (Minor) | **Effort / Impact:** Medium / Low
- **Reference:** Android UI Guidelines; Nielsen #4 (Consistency & standards)
- **Affected Flow & Location:** All 7 layouts (`66x HardcodedText` Lint warnings; `values/strings.xml` has only 3 entries).
- **User Impact:** Blocks localisation and central copy maintenance.
- **Concrete Fix:** Extract all XML text and `contentDescription` attributes to `res/values/strings.xml`.

#### UX-17: Duplicate `app_name` Announcements, Unlabelled `ProgressBar` & Decorative `crosshair`
- **Nielsen Severity:** **1** (Cosmetic) | **Effort / Impact:** Low / Low
- **Reference:** WCAG 2.2 AA (1.1.1, 4.1.2)
- **Affected Flow & Location:** `activity_splash.xml:10-30`, `sheet_permissions.xml:460-473`, `activity_main.xml:14-20`
- **Evidence:** Logo `ImageView`s announce `"Ratherbee"` immediately before `"Ratherbee"` `TextView`s; `splashProgress` lacks `contentDescription`; `crosshair` lacks `importantForAccessibility="no"`.
- **Concrete Fix:** Set `importantForAccessibility="no"` on decorative logos and `crosshair`; add `contentDescription="Loading"` to `splashProgress`.

#### UX-18: `statusCard` TalkBack Fragmentation, Mixed `Toast`/`Snackbar` & Indeterminate APK Progress
- **Nielsen Severity:** **1** (Cosmetic) | **Effort / Impact:** Low / Low
- **Reference:** Nielsen #4; WCAG 2.2 AA (4.1.2)
- **Affected Flow & Location:** `activity_main.xml:86-147`, `ui/RouteSheet.kt:87, 105`, `sideload/.../UpdateChecker.kt:101`
- **Evidence:** `statusCard` delegates copy semantics to a `14dp` child icon; `RouteSheet` mixes `Snackbar` and `Toast`; `UpdateChecker` shows an indeterminate spinner for up to 100 MB downloads.
- **Concrete Fix:** Set a unified `contentDescription` on `statusCard`, standardise on `Snackbar`, and display download percentage.

---

## 7. Privacy-Preserving UX Metrics & Testing Plan

### 7A. Zero-Tracking Production Metrics (Google Play Console / Android Vitals)
To honour Ratherbee's **"no account, no ads, no tracking"** commitment, **no third-party analytics SDKs** (e.g., Firebase Analytics, Mixpanel, Sentry) may be added to production builds. All production telemetry relies solely on built-in, anonymised **Google Play Console / Android Vitals**:

| Metric | Source (Zero-SDK) | UX Health Proxy | Target Threshold | Bad-Behaviour Trigger |
|---|---|---|---|---|
| **Cold Start Time** (`TTID`) | Android Vitals | Splash + `MainActivity` launch speed | **<= 1,500 ms** (p90) | **> 5,000 ms** |
| **Warm Start Time** | Android Vitals | App-switching responsiveness (target app <-> Ratherbee) | **<= 800 ms** (p90) | **> 2,000 ms** |
| **Slow / Frozen Frame Rate** | Android Vitals | MapLibre pan/zoom, bottom sheet & joystick smoothness | **< 5% slow**, **< 0.1% frozen** | **>= 50% slow** / **>= 0.1% frozen** |
| **Crash-Free Sessions** | Android Vitals | Stability across service, overlay, GPX & bookmarks | **>= 99.8%** (`<= 0.2%` user-perceived) | **>= 1.09%** user-perceived crash rate |
| **User-Perceived ANR Rate** | Android Vitals | Main-thread stalls (GPX/network I/O) | **<= 0.10%** | **>= 0.47%** |
| **D1 / D7 Retention & Uninstalls** | Play Console Stats | Onboarding friction (`PermissionsSheet`) & utility fit | **Stable / rising D7** | **> 15% relative D1 uninstall spike** |

### 7B. Structured Usability Testing Protocol (Lab / Closed-Test Builds)

**Participant Profile:** 5–8 Android users (mix of developers/testers and first-time mock-GPS users) on `360dp`-width devices at `1.0x` and `1.3x` font scale.

#### Exact Task Scripts (5 Core Journeys)
1. **Task 1 (First-Run Setup):** *"Open Ratherbee for the first time and complete all required steps so the app is ready to mock your location."*
2. **Task 2 (Search & Mock):** *"Search for Perth CBD (or paste coordinates), start mocking that location, then pan the map away and stop the mock."*
3. **Task 3 (Floating Joystick):** *"Enable the floating joystick overlay, switch to Bike speed, move your mocked location north-east for 3 seconds, and close the overlay."*
4. **Task 4 (Simulated Route):** *"Create a 2-waypoint route (or import the sample GPX), set it to Drive speed with Loop disabled, and start route playback."*
5. **Task 5 (Saved Places):** *"Save your current map location as 'Test Spot', pan somewhere else, reopen Saved Locations to jump back to 'Test Spot', then delete it."*

#### Quantitative Metrics & Maestro Benchmark Targets

| Metric | Measurement Method | Target Benchmark |
|---|---|---|
| **Task Completion Rate (%)** | % of participants completing task unassisted | **>= 90%** across Tasks 2–5; **>= 80%** on Task 1 |
| **Time on Task (s)** | Stopwatch / Maestro step timing | Task 1: **<= 90s**; Tasks 2, 3, 5: **<= 25s**; Task 4: **<= 45s** |
| **Tap Count vs Optimal Path** | Screen recording / Maestro tap log | Within **+2 taps** of optimal path |
| **Error / Backtrack Rate** | Wrong taps, permission loops, unintended dismissals | **<= 1 error** per task |
| **First-Run Setup Drop-Off Point** | Step at which participants stall/abandon in `PermissionsSheet` | **0% abandonment** at Developer Options / Notifications |
| **Accessibility & Layout Compliance Score** | Maestro (`1.0x` & `1.3x` font scale) + `uiautomator dump` | **0** button-wrap failures, **0** `< 48dp` targets, **0** unlabelled controls |

#### System Usability Scale (SUS) Instrument & Scoring Rubric
Administer immediately post-session (1 = *Strongly Disagree* to 5 = *Strongly Agree*):
1. I think that I would like to use Ratherbee frequently.
2. I found Ratherbee unnecessarily complex.
3. I thought Ratherbee was easy to use.
4. I think that I would need the support of a technical person to be able to use Ratherbee.
5. I found the various functions in Ratherbee were well integrated.
6. I thought there was too much inconsistency in Ratherbee.
7. I would imagine that most people would learn to use Ratherbee very quickly.
8. I found Ratherbee very cumbersome to use.
9. I felt very confident using Ratherbee.
10. I needed to learn a lot of things before I could get going with Ratherbee.

**Scoring Rubric:** For odd items (1, 3, 5, 7, 9), score `(response - 1)`. For even items (2, 4, 6, 8, 10), score `(5 - response)`. Sum all 10 scores and multiply by `2.5` to obtain a **0–100 SUS score**. **Benchmarks:** `< 51` = Poor (action required), `68` = Industry Average, `>= 80` = Strong / Board-Ready.

---

## 8. Prioritised Remediation Roadmap

1. **Pre-Release Blockers (Must Fix Before Next Release):**
   - `UX-01` & `UX-06`: Fix `JoystickOverlay` TalkBack/focusability, `>= 48dp` speed/close targets, 250ms Toast spam, and `lat = 0.0` nudge bug.
   - `UX-02`: Add accessible Move Up / Move Down actions to `RouteSheet` waypoints.
   - `UX-03` & `UX-04`: Distinguish HTTP/network errors from empty search results; add loading indicators and offline MapLibre tile error handling.
   - `UX-05` & `UX-07`: Keep an in-app `"Stop"` control visible when panned >15m; add Developer Options unlock guidance and API 33+ notification settings fallback.
   - `UX-08`: Fix `btnEmptySearch`/`btnEmptyPaste` `360dp × 1.3x` clipping risk.
2. **Quick Wins (Low Effort, Immediate Polish):**
   - `UX-09`, `UX-10`, `UX-11`, `UX-12`: Add `maxLines="1"` to chips/links, `autoSizeTextType` on dock buttons, `minHeight="48dp"` on the 7 undersized controls, and lighten `outline_strong` to `#5A5A60`.
   - `UX-14`, `UX-17`, `UX-18`: Switch Save dialog to `MaterialAlertDialogBuilder`, deduplicate `"Ratherbee"` TalkBack announcements, label `splashProgress`, and unify `statusCard` `contentDescription`.
3. **Post-Release Enhancements:**
   - `UX-13`, `UX-15`, `UX-16`: Persist draft route waypoints, add Photon multi-result disambiguation, broadcast route completion to `MainActivity`, and extract all hardcoded XML strings to `strings.xml`.

---

## 9. Appendix: Reproducibility & Artefacts

- **Gradle Lint Command:** `GRADLE_USER_HOME=/tmp/gradle-home GRADLE_RO_DEP_CACHE=/home/codie/.gradle/caches ./gradlew --offline --no-daemon lintPlayRelease` (exit `0`; `0` errors, `110` warnings).
- **Artefacts Saved (`ux-audit/artifacts/`):**
  - `lint-results-playRelease.txt` & `lint-results-playRelease.xml` — Full AGP Lint report.
  - `lint-ux-summary.txt` — Categorised UI/UX/i18n Lint warning counts.
  - `maestro/01_onboarding_permissions.yaml` through `05_bookmarks.yaml` & `maestro/README.md` — Ready-to-run Maestro flows for `1.0x` and `1.3x` font-scale verification (**Requires Live Device Verification**).
