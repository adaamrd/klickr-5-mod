# TASK.md — Klick'r 5.0.0-beta01 Custom Mod (4-Phase Atomic Roadmap)

- **Workspace:** `raadrd9/klickr-5-mod` (branch `mod-5.0.0-beta01`, base `ea4d2be` — Remote Agents / GitHub Actions / Colab)
- **Target:** Poco F6 Global — `Android 16 (API 36)`, `HyperOS`, `arm64-v8a`, `Non-Root`, `16 KB` alignment mandatory
- **Locks:** `CPP_LOCK=LOCKED` (Phases 1–3) | `SCHEMA_LOCK=LOCKED` (`DB v29`) | `APP_ID_LOCK=com.buzbuz.smartautoclicker` | `KOTLIN_REFLECT=KEEP`
- **Commit Rule:** One atomic commit per completed slice (`slice(S1.1): ...`). Only `Verifier (Hydrogen xhigh)` runs `./gradlew`.

---

## PHASE 1 — Critical R8 Crash, Beta Fixes & Android 16 / HyperOS Stability (`CPP_LOCK=LOCKED`)

### [x] S1.1 — Fix R8 `PermissionAccessibilityService` Crash + Harden Callable Refs
- **GOAL:** Eliminate `KotlinReflectionInternalError` when tapping `Accessibility service` in `fDroidRelease` and prevent latent R8 crashes on `EventsMoveActions`.
- **CONTEXT:**
  - `feature/launcher/.../domain/usecase/ServicePermissionsUseCase.kt:71-74` (`serviceConnection::isServiceStarted`)
  - `core/common/permissions/.../domain/model/PermissionAccessibilityService.kt:38-42` (`data class` logged via `PermissionsControllerImpl.kt:110`)
  - `feature/overlay-config-smart/.../ui/scenario/events/EventsPage.kt:131-142, 151` (`EventsMoveActions` receiving `viewModel::*`)
  - `smartautoclicker/proguard-rules.pro`
- **DON'T TOUCH:** `core/common/intents/**`, `libs.kotlin.reflect`, `core/smart/detection/src/main/cpp/**`, `core/smart/database/**`.
- **DONE MEANS:**
  1. `ServicePermissionsUseCase.kt:73` uses `{ serviceConnection.isServiceStarted() }`.
  2. `PermissionAccessibilityService` implements explicit `override fun toString()` excluding `isServiceRunning`.
  3. `EventsMoveActions` instantiation uses lambdas (no `::`).
  4. `python3 scripts/static_gate.py` returns `RESULT: PASS` (`0` R8 violations) and `:core:common:permissions:testFDroidDebugUnitTest :feature:launcher:testFDroidDebugUnitTest` pass.
- **IF STUCK:** Stop after 2 attempts; log exact R8/compiler error in `HANDOFF.md`, run `/clear`, escalate to `Hydrogen xhigh`.

### [x] S1.2 — Fix Issue `#1140` (`Test Screen Event` Touch Freeze)
- **GOAL:** Keep floating toolbar, system navigation gestures, and notification shade 100% responsive after successful image detection in `Test Screen Event`.
- **CONTEXT:**
  - `core/common/overlays/.../composable/ScreenOverlay.kt:57` & `.../internal/window/menu/ScreenOverlayWindow.kt:150-161, 179-205`
  - `feature/overlay-debugging/.../ui/dialog/live/DetectionResultsScreenOverlay.kt:42-49`
  - `feature/overlay-debugging/.../ui/dialog/live/eventtry/TryEventMenu.kt` & `TryEventViewModel.kt`
  - `core/smart/processing/.../domain/trying/ScenarioTry.kt:49-66` (`ImageEventTry`)
- **DON'T TOUCH:** Interactive touch-capture behavior of `ClickPositionSelectorMenu`, gesture recorder, or condition capture overlays; `cpp/**`; `database/**`.
- **DONE MEANS:**
  1. `ScreenOverlay` & `ScreenOverlayLayer` support `touchable: Boolean = true`; `ScreenOverlayWindow` retains `FLAG_NOT_TOUCHABLE` whenever all visible layers have `touchable == false`.
  2. `DetectionResultsScreenOverlay` passes `touchable = false`.
  3. `TryEventScreen` / `ImageEventTry` exposes a Dry-Run mode (detection-only default or safe cooldown `>= 500ms`) so real gesture floods cannot lock UI.
  4. Unit tests in `:core:common:overlays`, `:feature:overlay-debugging`, `:core:smart:processing` pass.
- **IF STUCK:** Stop after 2 attempts; verify `WindowManager.LayoutParams.flags` diff in `HANDOFF.md` and escalate to `Hydrogen xhigh`.

### [x] S1.3 — Fix Issue `#1128` (`±` Sign Toggle) + `DirectDownloadModelRemoteDataSource` Hardening
- **GOAL:** Guarantee negative offset entry on all OEM keyboards and eliminate FD leak / hanging network calls in `fDroid` OCR model downloads.
- **CONTEXT:**
  - `feature/overlay-config-smart/.../ui/common/position/CoordinateField.kt:49-107`
  - `core/smart/detection-models/src/fDroid/.../text/data/DirectDownloadModelRemoteDataSource.kt:97-155`
- **DON'T TOUCH:** `core/smart/detection-models/src/playStore/**`, `cpp/**`, `database/**`.
- **DONE MEANS:**
  1. `CoordinateField` renders a compact `±` sign-toggle button when `allowNegative = true` (preserves counter-reference behavior).
  2. `DirectDownloadModelRemoteDataSource` sets `connectTimeout`/`readTimeout`, checks `responseCode == 200`, and closes `ZipFile` via `.use { ... }`.
  3. Targeted unit tests pass and `static_gate.py` passes.
- **IF STUCK:** Stop after 2 attempts; document issue in `HANDOFF.md` and `/clear`.

### [x] S1.4 — Android 16 `MediaProjection` Reliability & HyperOS Permissions Assistant
- **GOAL:** Prevent silent capture failures and streamline Android 16 / HyperOS permission setup.
- **CONTEXT:**
  - `core/common/settings/.../SettingsRepository.kt` & `SettingsDataSource.kt` (`isEntireScreenCaptureForced`)
  - `core/common/display/.../internal/recorder/DisplayRecorderImpl.kt:99-112` & `MediaProjectionProxy.kt:122-129`
  - `core/common/permissions/.../domain/model/PermissionOverlay.kt`
  - `feature/launcher/.../ui/settings/permissions/PermissionsScreen.kt` & `core/common/quality/...`
- **DON'T TOUCH:** `cpp/**`, `database/**`.
- **DONE MEANS:**
  1. `Force entire screen` defaults to `true` on `SDK_INT >= 35`.
  2. `DisplayRecorderImpl.validateScreenCapture()` returns `false` if timeout elapses with zero frames.
  3. `MediaProjectionProxy` implements API 34+ `onCapturedContentVisibilityChanged` & `onCapturedContentResize` callbacks safely.
  4. `PermissionOverlay` targets `Uri.parse("package:$packageName")` with fallback; `PermissionsScreen`/Troubleshooting distinguishes "enabled in Settings but killed by HyperOS" and provides safe direct links (`App Details` for `Allow restricted settings`, `Ignore Battery Optimizations`, HyperOS `Autostart` via `safeStartActivity`).
  5. **PHASE 1 RELEASE GATE:** Verifier runs `assembleFDroidRelease -PabiFilters=arm64-v8a` + `python3 scripts/static_gate.py --apk <apk>` -> `PASS` + deliver signed APK to `out/` & Drive.
- **IF STUCK:** Stop after 2 attempts; log exact API/lint failure in `HANDOFF.md` and escalate to `Hydrogen xhigh`.

---

## PHASE 2 — Auto-Accessibility & Advanced Binding in `Settings` (`CPP_LOCK=LOCKED`)

### [x] S2.1 — `WRITE_SECURE_SETTINGS` Append-Only Engine + `aShell You` / ADB Path + HyperOS `SecurityException` UX
- **GOAL:** Add a dedicated Settings section for Auto-Enabling Accessibility Service safely without ever wiping other enabled services.
- **CONTEXT:**
  - `smartautoclicker/src/main/AndroidManifest.xml` (`WRITE_SECURE_SETTINGS` with `tools:ignore="ProtectedPermissions"`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` — do NOT duplicate `INTERNET`, `POST_NOTIFICATIONS`, or `ShizukuProvider`)
  - `core/common/base/.../AppComponentsProvider` (`klickrServiceComponentName`)
  - `core/common/permissions/...` (`AutoAccessibilityEnabler` Append-Only helper)
  - `core/common/settings/...` (DataStore toggle for Auto-Accessibility)
  - `feature/launcher/.../ui/settings/SettingsScreen.kt` & `SettingsViewModel.kt` (wire `aShell You` copy + live grant status + `ShizukuPrivilegeGranter` & `WirelessAdbPrivilegeGranter` contracts from `:core:common:adb-auth`)
  - `smartautoclicker/.../ScenarioActivity.kt` & `ScenarioViewModel.kt` + `feature/quick-settings-tile/.../QSTileLauncherViewModel.kt` (`isIncludeAndroidResources = false` in QS-tile unit tests)
- **DON'T TOUCH:** `cpp/**`, `database/**`, `core/common/actions/**`, `core/common/intents/**`, `libs.kotlin.reflect`, existing scenario start contracts.
- **DONE MEANS:**
  1. Manifest declares `WRITE_SECURE_SETTINGS` (`tools:ignore="ProtectedPermissions"`).
  2. Append-Only helper parses `ENABLED_ACCESSIBILITY_SERVICES`, matches both `flattenToString()` & `flattenToShortString()`, appends Klick'r only if absent, sets `ACCESSIBILITY_ENABLED = 1`.
  3. Auto-triggers on toggle ON, `ScenarioActivity` resume (when enabled & `!isServiceStarted()`), Quick Tile pre-launch, and manual "Reconnect Now" button.
  4. Settings section shows live grant status, one-tap copy of `aShell You` / ADB grant commands (`pm grant` + `appops`), explicit HyperOS `SecurityException` guidance (`USB debugging (Security settings)` + reboot), and `translatable="false"` on all new English-only strings.
  5. Unit tests for Append-Only parser (empty, single, multi-service, short-name, already-present) pass.
- **IF STUCK:** Stop after 2 attempts; log exact failure in `HANDOFF.md` and `/clear`.

### [x] S2.2 — Optional `Shizuku 13.1.5` One-Tap Grant (`UserService` + AIDL)
- **GOAL:** Enable one-tap permission granting via Shizuku without adding any `.so` native libraries.
- **CONTEXT:**
  - `settings.gradle.kts` (`include(":core:common:adb-auth")`) & `gradle/libs.versions.toml` (`dev.rikka.shizuku:api:13.1.5`, `dev.rikka.shizuku:provider:13.1.5`)
  - `core/common/adb-auth/build.gradle.kts` (`buildFeatures.aidl = true`)
  - `core/common/adb-auth/src/main/aidl/.../IShizukuShellService.aidl` + `.../shizuku/ShizukuShellUserService.kt` + `.../shizuku/ShizukuPrivilegeGranterImpl.kt` + dedicated `.../shizuku/ShizukuAuthModule.kt` (NO shared Hilt module with `S2.3`)
  - `smartautoclicker/proguard-rules.pro` (`-keep` for `rikka.shizuku.**`, `ShizukuShellUserService`, and AIDL `IInterface`)
- **DON'T TOUCH:** `core/common/actions/**` (NO touch injection via Shizuku), `cpp/**`, `database/**`, `wireless/**`, duplicate `ShizukuProvider` in manifest.
- **DONE MEANS:**
  1. Shizuku `UserServiceArgs` executes `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`, `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`, `appops set <pkg> RUN_ANY_IN_BACKGROUND allow` (NO `Shizuku.newProcess`).
  2. Gracefully handles Shizuku not installed, not running, or permission denied without crashes.
  3. Captures `SecurityException` / permission denial in output and surfaces HyperOS guidance.
  4. Unit tests + `static_gate.py --mode strict` pass.
- **IF STUCK:** Stop after 2 attempts; log binder/AIDL/R8 error in `HANDOFF.md` and escalate to `Hydrogen xhigh`.

### [x] S2.3 — Built-in Wireless Debugging Pairing (`libadb-android:5c2acd4a0b` + `conscrypt-android:2.10.0` + `RemoteInput`)
- **GOAL:** Allow self-granting `WRITE_SECURE_SETTINGS` & `appops` directly via Android Wireless Debugging Pair Code with strict Android 16 `16 KB`, `PendingIntent`, and R8 compliance.
- **CONTEXT:**
  - `settings.gradle.kts`: scoped JitPack `maven("https://jitpack.io") { content { includeGroupByRegex("com\\.github\\.MuntashirAkon.*") } }`
  - `gradle/libs.versions.toml`: primary pin `com.github.MuntashirAkon:libadb-android:5c2acd4a0b` (pure-Java `spake2-java:3.0.0`, `bcprov-jdk15to18:1.87`, `AdbConnection.Builder` fix) + `org.bouncycastle:bcpkix-jdk15to18:1.87` + `org.conscrypt:conscrypt-android:2.10.0` (NEVER `< 2.8.0`). Fallback ONLY if JitPack fails to build `5c2acd4a0b`: `libadb-android:3.1.1` + `bcpkix-jdk15to18:1.81` + verify `spake2-android` `.so` is `0x4000`-aligned.
  - `smartautoclicker/build.gradle.kts`: `packaging.resources.excludes` for BouncyCastle `META-INF` (`META-INF/versions/9/OSGI-INF/MANIFEST.MF`, `META-INF/BCKEY.*`, `META-INF/BC1024KE.*`, `META-INF/BC2048KE.*`) + `:core:common:adb-auth` dependency ONLY.
  - `core/common/adb-auth/src/main/java/.../wireless/**` + dedicated `wireless/WirelessAuthModule.kt` + `core/common/adb-auth/src/main/AndroidManifest.xml` (receiver `android:exported="false"`).
  - `smartautoclicker/proguard-rules.pro` (`-keep` for `io.github.muntashirakon.adb.**`, `org.conscrypt.**`, `com.android.org.conscrypt.**`, BouncyCastle providers).
- **DON'T TOUCH:** `cpp/**`, `database/**`, `S2.1`/`S2.2` files (`shizuku/**`), `applicationId`, `signingConfigs`.
- **DONE MEANS:**
  1. Creates dedicated `NotificationChannel` and checks runtime `POST_NOTIFICATIONS` (or catches `SecurityException` and guides user to enable notifications) before posting the pairing notification.
  2. Opens Wireless Debugging settings + discovers `_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp` via `NsdManager` (`ACCESS_WIFI_STATE` + `CHANGE_WIFI_MULTICAST_STATE`).
  3. `RemoteInput` notification uses `PendingIntent.FLAG_MUTABLE` with an **explicit** `Intent(context, AdbPairingNotificationReceiver::class.java)` and `android:exported="false"`; `onReceive` uses `goAsync()` + `Dispatchers.IO` (NEVER networking on main thread) to pair, connect, run the 3 grant commands, and surface HyperOS `SecurityException` guidance.
  4. R8 keep rules added for Conscrypt / `libadb` / BouncyCastle in `proguard-rules.pro`.
  5. **PHASE 2 RELEASE GATE:** Verifier runs `assembleFDroidRelease -PabiFilters=arm64-v8a` (with `JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` and `ORG_GRADLE_PROJECT_signing*` + `trap` symlink) + `python3 scripts/static_gate.py --mode strict --apk <apk>` confirming `0x4000` (`16 KB`) alignment on **EVERY** `.so` (including `libconscrypt_jni.so`, plus `libspake2.so` if fallback `3.1.1` was used) + `DT_NEEDED` clean + `apksigner verify` -> `PASS` + deliver signed APK & mirror `harness/` to Drive.
- **IF STUCK:** Stop after 2 attempts; if JitPack fails on `5c2acd4a0b`, execute documented `3.1.1` + `bcpkix:1.81` fallback and verify `.so` alignment; otherwise log exact error in `HANDOFF.md` and escalate to `Hydrogen xhigh`.

---

## PHASE 3 — Kotlin Engine Performance, Landscape Mini-HUD & eFootball Power Pack (`CPP_LOCK=LOCKED`)

### [ ] S3.1 — Engine Efficiency: `frameGenerationId` Dirty-Check + `ScalingManager 16/64` + `Adaptive FPS`
- **GOAL:** Cut idle CPU/heat by 60–85% on Poco F6 and unlock fast `directPixelsCopyTo` without modifying C++.
- **CONTEXT:**
  - `core/common/display/.../internal/recorder/ImageReaderProxy.kt:63-128`
  - `core/smart/processing/.../data/scaling/ScalingManager.kt:76-90`
  - `core/smart/processing/.../data/DetectorEngine.kt:389-409` & `ScenarioProcessor.kt`
  - `core/common/settings/...` (Adaptive FPS DataStore toggle)
- **DON'T TOUCH:** `cpp/**`, `database/**`, `feature/launcher/**`.
- **DONE MEANS:**
  1. `ImageReaderProxy` exposes monotonic `frameGenerationId` incremented only on new `ImageReader` frames.
  2. `DetectorEngine`/`ScenarioProcessor` skips redundant `ScreenCondition` matching when frame unchanged (still evaluates timers, counters, held pointers, and watchdog).
  3. `ScalingManager` aligns `scaledScreenSize.x` to multiple of `16` (or `64` if `>= 128`) clamped to display size.
  4. Adaptive FPS steps down to idle `3 FPS` after `2s` static frames and snaps back instantly on frame change/action.
  5. Unit tests in `:core:common:display` & `:core:smart:processing` pass.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

### [ ] S3.2 — `Humanizer` (Gaussian / `%` Jitter / Bezier) + `UserTouchWatcher` Grace Pause (`ownGestureWindow`)
- **GOAL:** Upgrade randomization beyond fixed `±5px/±5ms` and add safe user-touch grace pause that never triggers on Klick'r's own clicks.
- **CONTEXT:**
  - `core/common/actions/.../internal/utils/RandomizerConfig.kt` & `.../gesture/ktx/RandomExt.kt:29-44`
  - `core/common/actions/.../internal/gesture/builder/AndroidGestureBuilderImpl.kt`
  - `core/common/actions/.../internal/gesture/UserTouchWatcher.kt:100-125` & `GestureExecutor.kt`
  - `core/common/settings/...` (`HumanizerProfile` + Grace Pause settings in DataStore)
- **DON'T TOUCH:** `cpp/**`, `database/**`, continued-stroke single-randomization invariant in `RandomExt.kt:29-31`.
- **DONE MEANS:**
  1. Configurable `HumanizerProfile` (Gaussian XY `±8..24px`, `%` duration/pause jitter, slight Quadratic Bezier swipe path).
  2. `UserTouchWatcher` active during detection with dual filter: `isFromUser()` AND `eventTime > lastDispatchedGestureEndUptimeMs + 80ms`, pausing detection for configurable `2–3s`.
  3. Unit tests verify continued strokes keep exact endpoint continuity and own gestures never trip grace pause.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

### [ ] S3.3 — eFootball Loop Reliability: `Freeze Watchdog`, `Coin-Guard`, `Step-Confirm`, `Persistent Counters`
- **GOAL:** Make 200–251+ repetitive eFootball loops resilient to server lag, network popups, freezes, and restarts.
- **CONTEXT:**
  - `core/smart/processing/.../data/processor/ScenarioProcessor.kt`, `ActionExecutor.kt`, `state/CountersState.kt`
  - `core/common/settings/...` (DataStore config & checkpoint storage)
- **DON'T TOUCH:** `cpp/**`, `database/**` (`DATABASE_VERSION = 29`).
- **DONE MEANS:**
  1. `Freeze Watchdog` computes zero-allocation `16×16` pixel grid hash; after `T` sec frozen, triggers configured recovery group or pauses with notification/vibration.
  2. `Step-Confirm` (wait-until-gone bounded by `maxWaitMs`) prevents double-taps on lag; `Abort-Chain` halts remaining actions if Watchdog or `Safety/Coin-Guard` triggers.
  3. `Persistent Counters` checkpoints selected counters in DataStore and supports resume/reset.
  4. Unit tests cover watchdog trigger/reset, step-confirm timeout, and counter checkpoint restore.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

### [ ] S3.4 — Landscape Horizontal Pill + Collapsible `Mini-HUD` + Fix Issue `#944`
- **GOAL:** Minimize screen obstruction in Landscape eFootball and make live debug overlay 100% touch-through.
- **CONTEXT:**
  - `core/common/designsystem/.../components/overlay/OverlayMenu.kt`
  - `core/common/overlays/.../internal/window/menu/MenuWindowHost.kt`
  - `feature/overlay-config-smart/.../ui/mainmenu/MainMenu.kt` & `MainMenuModel.kt`
- **DON'T TOUCH:** `core/smart/detection/**`, `core/smart/database/**`, `Modifier.tutorialMonitored`.
- **DONE MEANS:**
  1. `MainMenu` renders as a compact horizontal pill in Landscape while preserving `LookaheadScope` smooth resizing.
  2. Collapse toggle shrinks menu to edge-pinned translucent `Mini-HUD` (`alpha 0.35`) with live pulse dot, pinned counter badge, and FPS; tap = play/pause, long-press = expand.
  3. `LiveDebuggingPanel` moved to `ScreenOverlay(touchable = false)` (`FLAG_NOT_TOUCHABLE`), resolving Issue `#944`.
  4. Targeted UI/overlay tests pass.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

### [ ] S3.5 — Live `Quick Event Group Switcher` + 30-Event Ring-Buffer Diagnostic Log
- **GOAL:** Toggle `Event Groups` live without stopping `MediaProjection` and inspect why a condition matched/missed.
- **CONTEXT:**
  - `feature/overlay-config-smart/.../ui/mainmenu/MainMenu.kt` & `MainMenuModel.kt`
  - `core/smart/processing/.../state/EventsState.kt` & `SmartProcessingRepository.kt`
  - `feature/overlay-debugging/...`
- **DON'T TOUCH:** `cpp/**`, `database/**`.
- **DONE MEANS:**
  1. Compact group-switcher sheet from floating menu toggles any `EventGroup` live mid-run.
  2. Bounded 30-entry ring buffer shows condition name, actual confidence vs threshold, and duration.
  3. Targeted unit tests pass.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

### [ ] S3.6 — Launcher & Backup Material 3 UX Polish (Keep `kotlin-reflect` Untouched)
- **GOAL:** Modernize `Scenarios` and `Backup` screens with tags/pins, durations, clean creation dialog, and backup metadata.
- **CONTEXT:**
  - `feature/launcher/.../ui/scenarios/**` (list, cards, creation dialog)
  - `feature/backup/**` (UI only; do NOT alter backup JSON schema)
  - `core/common/settings/...` (DataStore scenario tags/pins & last-backup timestamp)
- **DON'T TOUCH:** `libs.kotlin.reflect`, `core/common/intents/**`, `core/smart/database/**`, backup JSON format, `cpp/**`.
- **DONE MEANS:**
  1. Scenario cards show computed duration + group/event counts + tag/pin filter via DataStore.
  2. Scenario creation dialog uses placeholder instead of literal `"Default name"` pre-fill.
  3. Backup screen displays last-backup timestamp and estimated export size.
  4. **PHASE 3 RELEASE GATE:** Verifier passes `static_gate.py --mode strict` + compile-first + targeted tests + pushes to `mod-5.0.0-beta01`; signed `assembleFDroidRelease -PabiFilters=arm64-v8a` + `static_gate.py --apk` runs via GitHub Actions (`build-mod-release.yml`) or Colab when keystore is mounted.
- **IF STUCK:** Stop after 2 attempts; log in `HANDOFF.md` and `/clear`.

---

## PHASE 4 — Native C++ Turbo Engine (`CPP_LOCK=UNLOCKED` — Single Clean Native Rebuild)

### [ ] S4.1 — OpenCV `4.14.0` + NCNN `20261020` + Unlock `NEON / FP16 / OpenMP` + `DT_NEEDED` Audit
- **GOAL:** Unlock full Snapdragon 8s Gen 3 (`arm64-v8a`) SIMD/FP16/OpenMP throughput with verified `16 KB` + `DT_NEEDED` safety.
- **CONTEXT:**
  - `gradle/libs.versions.toml` (`openCv = "4.14.0"`, `ncnn = "20261020"`)
  - `core/smart/detection/build.gradle.kts:70-125`
  - `core/smart/detection/src/main/cpp/detector/matching/text/detection/text_detector.cpp` & `.../recognition/alphabet_recognizer.cpp:24-28`
- **DON'T TOUCH:** `correction.hpp` / `APP_ID_LOCK`, `core/smart/database/**`.
- **DONE MEANS:**
  1. CMake sets `-DCV_DISABLE_OPTIMIZATION=OFF`, `-DNCNN_FP16=ON`, `-DNCNN_OPENMP=ON`, keeps `-DNCNN_INT8=OFF` and `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`.
  2. NCNN `opt.use_fp16_* = true` enabled and `opt.num_threads` capped at `2..4`.
  3. `assembleFDroidRelease -PabiFilters=arm64-v8a` compiles cleanly with NDK `28.2.13676358`.
  4. `python3 scripts/static_gate.py --cpp-unlocked --apk <apk>` confirms ALL `.so` are `0x4000` aligned AND `readelf -d` verifies any non-system `DT_NEEDED` (e.g. `libomp.so`) is either packaged in `lib/arm64-v8a/` (`0x4000`) or statically linked (`-static-openmp`).
- **IF STUCK:** Stop after 2 attempts; if `libomp.so` is missing from APK or fails `0x4000`, switch to `-static-openmp` or document exact linker error in `HANDOFF.md` and escalate to `Hydrogen xhigh`.

### [ ] S4.2 — C++ `HSV ROI` Crop + `HSV ColorMatcher` + `Digits-Only OCR` + OCR Throttle
- **GOAL:** Eliminate full-screen HSV conversions, improve color matching under game lighting shifts, and accelerate numeric OCR.
- **CONTEXT:**
  - `core/smart/detection/src/main/cpp/detector/matching/template/template_matcher.cpp:131-136` & `.../images/detection_image.cpp:36-50`
  - `core/smart/detection/src/main/cpp/detector/matching/color/color_matcher.cpp:48-74`
  - `core/smart/detection/src/main/cpp/detector/matching/text/text_matcher.cpp:80-120`
  - `core/smart/processing/.../data/processor/ConditionsVerifier.kt` (OCR min-interval throttle)
- **DON'T TOUCH:** `correction.hpp` / `APP_ID_LOCK`, `core/smart/database/**`.
- **DONE MEANS:**
  1. `template_matcher.cpp` converts HSV only on cropped `resultArea` (zero full-frame `getHsvMat()` allocation).
  2. `color_matcher.cpp` supports HSV tolerance + pixel-ratio matching while preserving existing RGB mean compatibility.
  3. `matchNumber` applies Digits-Only (`0-9:+-,.`) character filtering + `ConditionsVerifier.kt` throttles OCR interval cleanly.
  4. **FINAL PHASE 4 RELEASE GATE:** Verifier passes `static_gate.py --mode strict --cpp-unlocked` + targeted tests + pushes to `mod-5.0.0-beta01`; final signed `assembleFDroidRelease -PabiFilters=arm64-v8a` + `static_gate.py --cpp-unlocked --apk` runs via GitHub Actions (`build-mod-release.yml` with `cpp_unlocked=true`) or Colab when keystore is mounted.
- **IF STUCK:** Stop after 2 attempts; log exact C++/JNI error in `HANDOFF.md` and escalate to `Hydrogen xhigh`.
