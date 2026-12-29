---
name: klickr-bugs-and-hyperos-auth
description: Fix Klick'r 5.0.0-beta01 R8/beta bugs (#1140, #1128, ZipFile leak, MediaProjection API 36) and build the Settings Auto-Accessibility section (WRITE_SECURE_SETTINGS Append-Only, Shizuku 13.1.5 + AIDL, Wireless Pairing via libadb-android:5c2acd4a0b + conscrypt 2.10.0, aShell You).
---

# Klick'r Core Bugs & HyperOS Auto-Accessibility (Phases 1–2)

## Trigger Scope
- **Use when:** Implementing Phase 1 (`S1.1–S1.4`) bug/stability fixes or Phase 2 (`S2.1–S2.3`) Auto-Accessibility & pairing flows.
- **Do NOT use when:** Editing Landscape Mini-HUD/Compose overhaul (Phase 3), processing engine optimizations (Phase 3), or C++/CMake (Phase 4).

## Module Ownership
- **Allowed:**
  - Core & Features: `core/common/permissions`, `core/common/quality`, `core/common/accessibility`, `core/common/display`, `core/common/settings`, `core/common/adb-auth` (isolated Phase 2 module with `buildFeatures.aidl = true`), `core/common/overlays/.../ScreenOverlay*`, `feature/overlay-debugging`, `feature/overlay-config-smart/.../CoordinateField.kt`, `core/smart/detection-models/src/fDroid`, `feature/launcher/**` (`settings/**` & `build.gradle.kts`), `feature/quick-settings-tile/**`, `smartautoclicker/.../ScenarioActivity.kt` & `ScenarioViewModel.kt`.
  - Build & Manifest: `settings.gradle.kts` (scoped JitPack for `com.github.MuntashirAkon.*` + `:core:common:adb-auth` ONLY), `gradle/libs.versions.toml`, `smartautoclicker/build.gradle.kts` (`packaging.resources.excludes` + `:core:common:adb-auth` dep ONLY — NEVER alter `applicationId` or `signingConfigs`), `smartautoclicker/src/main/AndroidManifest.xml`, `smartautoclicker/proguard-rules.pro`.
- **Forbidden:** `core/smart/detection/src/main/cpp/**`, `core/smart/detection/src/CMakeLists.txt`, `core/smart/detection/build.gradle.kts`, `core/smart/database/**`, `core/common/intents/**`, `core/common/actions/**`.

## Mandatory Gotchas
1. **R8 Callable-Ref Ban & i18n Lint:** NEVER pass `::methodRef` into any `data class`. Mark every new English-only string in `values/strings.xml` with `translatable="false"` to prevent `MissingTranslation` errors in `lintFDroidDebug`. Keep `libs.kotlin.reflect` untouched.
2. **Wave 2B Hilt Disjoint Ownership:** Do NOT create one shared Hilt module skeleton in `:core:common:adb-auth`. `builder-s2-2` creates `shizuku/ShizukuAuthModule.kt` and `builder-s2-3` creates `wireless/WirelessAuthModule.kt` so parallel builders have zero file collisions.
3. **Auto-Accessibility Append-Only (`S2.1`):**
   - Declare `<uses-permission android:name="android.permission.WRITE_SECURE_SETTINGS" tools:ignore="ProtectedPermissions" />` in `smartautoclicker/src/main/AndroidManifest.xml`.
   - Read `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, split by `:`, check BOTH `flattenToString()` and `flattenToShortString()`, append Klick'r ONLY if absent (NEVER wipe other services), then set `ACCESSIBILITY_ENABLED = 1`. When the service is stopped/killed (`Crashed services` on HyperOS, e.g. after `SwipeUpClean`) while still listed, use `forceCycle = true` (remove → `delay(500ms)` → restore inside `NonCancellable` while preserving other services) + set `ACCESSIBILITY_ENABLED = 1`.
   - Auto-trigger on toggle ON, `ScenarioActivity` resume (when enabled & `!isServiceStarted()`), Quick Tile pre-launch (`QSTileLauncherViewModel`), and manual "Reconnect Now".
   - Note: `feature/quick-settings-tile/build.gradle.kts:31` sets `testOptions.unitTests.isIncludeAndroidResources = false` — do NOT rely on Robolectric resources in QS-tile unit tests.
   - Catch `SecurityException` explicitly and guide HyperOS users to `USB debugging (Security settings)` + reboot.
4. **Shizuku `13.1.5` (`S2.2`):**
   - Use `dev.rikka.shizuku:api:13.1.5` + `provider:13.1.5` (0 `.so`). Enable `buildFeatures.aidl = true` in `core/common/adb-auth/build.gradle.kts`.
   - Execute grants via `Shizuku.UserServiceArgs` (NEVER deprecated/private `Shizuku.newProcess`): `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`, `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`, `appops set <pkg> RUN_ANY_IN_BACKGROUND allow`, plus optional `appops set <pkg> PROJECT_MEDIA allow` (verified accepted on Poco F6 HyperOS Android 16; treat `PROJECT_MEDIA` failure as non-fatal inside batch `grantPrivileges()` since some OEM ROMs restrict it).
   - **KEEP `rikka.shizuku.ShizukuProvider` declared in `core/common/adb-auth/src/main/AndroidManifest.xml`** (`dev.rikka.shizuku:provider:13.1.5` does NOT merge `<provider>` automatically; it only merges `API_V23` permission and `V3_SUPPORT` meta-data, along with `<queries>` for `moe.shizuku.privileged.api`). Add R8 `-keep` rules for `rikka.shizuku.**`, `ShizukuShellUserService`, and the AIDL `IInterface`.
5. **Wireless Debugging Pairing (`S2.3`):**
   - **Primary pin:** `com.github.MuntashirAkon:libadb-android:5c2acd4a0b` (HEAD commit Dec 14, 2026: pure-Java `spake2-java:3.0.0`, `bcprov-jdk15to18:1.87`, `AdbConnection.Builder` fix) + `org.bouncycastle:bcpkix-jdk15to18:1.87` + `org.conscrypt:conscrypt-android:2.10.0` (NEVER `< 2.8.0`).
   - **Fallback ONLY if JitPack fails to build `5c2acd4a0b`:** fall back to `com.github.MuntashirAkon:libadb-android:3.1.1` paired with matching `org.bouncycastle:bcpkix-jdk15to18:1.81` and require Verifier to confirm `0x4000` (`16 KB`) on `spake2-android`'s `.so` as well as `libconscrypt_jni.so`.
   - **Manifest & Packaging:** Add `ACCESS_WIFI_STATE` and `CHANGE_WIFI_MULTICAST_STATE` (do NOT duplicate `INTERNET` or `POST_NOTIFICATIONS`). Exclude `META-INF/versions/9/OSGI-INF/MANIFEST.MF`, `META-INF/BCKEY.*`, `META-INF/BC1024KE.*`, `META-INF/BC2048KE.*` in `smartautoclicker/build.gradle.kts`.
   - **Android 14–16 Notification & Receiver Safety:** Create a dedicated `NotificationChannel` and check runtime `POST_NOTIFICATIONS` (or catch `SecurityException` and guide user to enable notifications) before posting the pairing notification. Build the `RemoteInput` `PendingIntent` with `PendingIntent.FLAG_MUTABLE` and an **explicit** `Intent(context, AdbPairingNotificationReceiver::class.java)`, with `android:exported="false"` on the receiver. Inside `onReceive`, ALWAYS use `goAsync()` + `Dispatchers.IO` (NEVER network on main thread; finish `PendingResult` in `finally`).
   - **R8 Keep Rules:** Keep `io.github.muntashirakon.adb.**`, `org.conscrypt.**`, `com.android.org.conscrypt.**`, and BouncyCastle provider classes in `smartautoclicker/proguard-rules.pro`.

## Verification Handoff (Run by Verifier Only)
- `python3 scripts/static_gate.py --mode strict`
- `./gradlew :core:common:adb-auth:testFDroidDebugUnitTest :core:common:permissions:testFDroidDebugUnitTest :core:common:settings:testFDroidDebugUnitTest :feature:launcher:testFDroidDebugUnitTest :feature:quick-settings-tile:testFDroidDebugUnitTest` + `lintFDroidDebug`
- Phase gate: `klickr-release-and-static-gate` (`assembleFDroidRelease` + `--apk` 16 KB & R8 verification).
