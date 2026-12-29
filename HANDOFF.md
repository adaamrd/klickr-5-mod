# HANDOFF.md — Phase 1 Interface Lock & Scout Findings

**Repo:** `/content/klickr-5-mod/src` | **Branch:** `mod-5.0.0-beta01` (`ea4d2be`)
**Scope:** Phase 1 (`S1.1`–`S1.4`) | **Locks:** `CPP_LOCK=LOCKED`, `SCHEMA_LOCK=LOCKED (DB v29)`, `APP_ID_LOCK=com.buzbuz.smartautoclicker`, `KOTLIN_REFLECT=KEEP`
**Toolchain:** Run `source /etc/profile.d/android-sdk.sh` before SDK/Gradle commands. Only **Verifier** runs `./gradlew`.

---

## 1. Static Gate Baseline & Repo-Wide Scans

- `python3 scripts/static_gate.py --mode strict` currently fails **only** on `r8-callable-ref` with exact 2 violations:
  1. `feature/launcher/src/main/java/com/buzbuz/smartautoclicker/feature/launcher/domain/usecase/ServicePermissionsUseCase.kt:71` (`[PermissionAccessibilityService]`, `serviceConnection::isServiceStarted` at `:73`)
  2. `feature/overlay-config-smart/src/main/java/com/buzbuz/smartautoclicker/feature/overlay/config/smart/ui/scenario/events/EventsPage.kt:131` (`[EventsMoveActions]`, `viewModel::startEventsMove`, `viewModel::toggleEventMoveSelection`, `viewModel::stopEventsMove` x2)
- Repo-wide scan found 4 `data class`es with function params (`ForwardTouchesElement`, `PermissionAccessibilityService`, `EventsPageActions`, `EventsMoveActions`); only the 2 sites above pass `::` refs. All 3 callers of `RequestServicePermissionsUseCase` (`ScenarioViewModel`, `TutorialListViewModel`, `QSTileLauncherViewModel`) already pass `{ ... }` lambdas.

---

## 2. Disjoint File Ownership Map (Wave 1B Builders)

Every source, resource, manifest, and test file below is assigned to **one** builder (zero collisions):

| Builder | Owned Main / Resource Files | Owned Test Files |
| :--- | :--- | :--- |
| `builder-s1-1` | `feature/launcher/.../domain/usecase/ServicePermissionsUseCase.kt`<br>`core/common/permissions/.../domain/model/PermissionAccessibilityService.kt`<br>`feature/overlay-config-smart/.../ui/scenario/events/EventsPage.kt`<br>`smartautoclicker/proguard-rules.pro` | New `PermissionAccessibilityServiceTest.kt` (`:core:common:permissions`)<br>New `ServicePermissionsUseCaseTest.kt` (`:feature:launcher`) |
| `builder-s1-2` | `core/common/overlays/.../composable/ScreenOverlay.kt`<br>`core/common/overlays/.../internal/window/menu/ScreenOverlayWindow.kt`<br>`feature/overlay-debugging/.../ui/dialog/live/DetectionResultsScreenOverlay.kt`<br>`feature/overlay-debugging/.../ui/dialog/live/eventtry/TryEventUiState.kt`<br>`feature/overlay-debugging/.../ui/dialog/live/eventtry/TryEventViewModel.kt`<br>`feature/overlay-debugging/.../ui/dialog/live/eventtry/TryEventMenu.kt`<br>`feature/overlay-debugging/.../domain/usecase/TryElementUseCase.kt`<br>`feature/overlay-debugging/src/main/res/values/strings.xml`<br>`core/smart/processing/.../domain/SmartProcessingRepository.kt`<br>`core/smart/processing/.../domain/SmartProcessingRepositoryImpl.kt`<br>`core/smart/processing/.../domain/trying/ScenarioTry.kt` | `OverlayWindowsIntegrationTests.kt` (`:core:common:overlays`)<br>`TryEventViewModelTest.kt` (`:feature:overlay-debugging`)<br>`TryElementUseCaseTest.kt` (`:feature:overlay-debugging`)<br>New `ScenarioTryTests.kt` (`:core:smart:processing`) |
| `builder-s1-3` | `feature/overlay-config-smart/.../ui/common/position/CoordinateField.kt`<br>`feature/overlay-config-smart/src/main/res/values/strings.xml`<br>`core/smart/detection-models/src/fDroid/.../text/data/DirectDownloadModelRemoteDataSource.kt` | New `CoordinateFieldTest.kt` (`:feature:overlay-config-smart`)<br>New `DirectDownloadModelRemoteDataSourceTest.kt` under `core/smart/detection-models/src/testFDroid/...` |
| `builder-s1-4` | `core/common/settings/.../engine/data/SettingsDataSource.kt`<br>`core/common/settings/.../engine/SettingsRepositoryImpl.kt`<br>`core/common/display/.../internal/recorder/DisplayRecorderImpl.kt`<br>`core/common/display/.../internal/recorder/MediaProjectionProxy.kt`<br>`core/common/permissions/.../domain/model/PermissionOverlay.kt`<br>`core/common/quality/...` (`AccessibilityTroubleshootingDialogHost.kt`, new helper if needed, `core/common/quality/src/main/res/values/strings.xml`)<br>`feature/launcher/.../ui/settings/permissions/PermissionsViewModel.kt`<br>`feature/launcher/.../ui/settings/permissions/PermissionsScreen.kt`<br>`feature/launcher/src/main/res/values/strings.xml`<br>`smartautoclicker/src/main/AndroidManifest.xml` (only if adding `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) | `SettingsDataSourceTests.kt`, `SettingsRepositoryImplTests.kt`<br>`DisplayRecorderTests.kt`<br>New `PermissionOverlayTest.kt` (`:core:common:permissions`)<br>`PermissionsViewModelTest.kt` (`:feature:launcher`)<br>`AccessibilityTroubleshootingViewModelTest.kt` / helper tests (`:core:common:quality`) |

---

## 3. Verified Contracts & Line-Exact Details per Slice

### S1.1 — R8 Callable-Ref Crash Fix (`builder-s1-1`)
- **`ServicePermissionsUseCase.kt`** (`feature/launcher/.../domain/usecase/ServicePermissionsUseCase.kt:71-74`):
  - Replace `isServiceRunning = serviceConnection::isServiceStarted` with `isServiceRunning = { serviceConnection.isServiceStarted() }`.
  - **Locked Contract:** Keep `enum class ServicePermission`, `data class ServicePermissionState(val permission: ServicePermission, val isGranted: Boolean)`, `fun getStates(): List<ServicePermissionState>`, `fun request(activity: ComponentActivity, permission: ServicePermission)` unchanged (`S1.4` `PermissionsViewModel` depends on them).
- **`PermissionAccessibilityService.kt`** (`core/common/permissions/.../domain/model/PermissionAccessibilityService.kt:38-42`):
  - Logged via string interpolation in `PermissionsControllerImpl.kt:110, 121, 141, 147`.
  - Add explicit `override fun toString(): String = "PermissionAccessibilityService(componentName=${componentName.flattenToShortString()}, optional=$optional)"` so R8 never touches reflection on `isServiceRunning`. Keep `data class` constructor/equality intact (`RequestServicePermissionsUseCaseTest.kt:81` asserts structural equality).
- **`EventsPage.kt`** (`feature/overlay-config-smart/.../ui/scenario/events/EventsPage.kt:131-143, 151-156`):
  - Replace `viewModel::startEventsMove`, `viewModel::toggleEventMoveSelection`, and both `viewModel::stopEventsMove` inside `EventsMoveActions(...)` with explicit lambdas `{ viewModel.startEventsMove() }`, `{ viewModel.toggleEventMoveSelection(it) }`, `{ viewModel.stopEventsMove() }`.
- **`smartautoclicker/proguard-rules.pro`**: Keep existing serialization/okhttp rules intact; do NOT remove `libs.kotlin.reflect` or modify `core/common/intents/**`.

### S1.2 — Issue `#1140` (`Test Screen Event` Touch Freeze) (`builder-s1-2`)
- **`ScreenOverlay.kt`** (`core/common/overlays/.../composable/ScreenOverlay.kt:57-99`):
  - Signature: `fun ScreenOverlay(visible: Boolean = true, touchable: Boolean = true, content: @Composable () -> Unit)` (default `touchable = true` preserves all untouched callers: `ClickPositionSelectorMenu`, `DumbClickPositionSelector`, `GestureEditorScreenOverlay`, `PixelSelectorScreenOverlay`, `ImageSelectorScreenOverlay`, `AreaSelectorScreenOverlay`, `ItemBriefScreenOverlay`).
  - Set `layer?.setTouchable(currentTouchable)` on creation in `DisposableEffect` and update in `SideEffect` via `layerHolder[0]?.setTouchable(touchable)`.
- **`ScreenOverlayWindow.kt`** (`core/common/overlays/.../internal/window/menu/ScreenOverlayWindow.kt:142-205`):
  - Add `var isTouchable: Boolean = true private set` + `@MainThread fun setTouchable(touchable: Boolean)` on `ScreenOverlayLayer` (triggering callback when changed).
  - In `updateWindowVisibility()`:
    - `val shown = layers.any(ScreenOverlayLayer::isVisible)`
    - `val touchable = layers.any { it.isVisible && it.isTouchable }`
    - `val flags = if (shown && touchable) SCREEN_OVERLAY_SHOWN_FLAGS else SCREEN_OVERLAY_HIDDEN_FLAGS` (`SCREEN_OVERLAY_HIDDEN_FLAGS` includes `WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE`).
  - **CRITICAL GOTCHA (`TouchForwarder`):** Update `ScreenOverlayWindow.isUnder(x: Int, y: Int)` (`:142-143`) to also require `(layoutParams.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE) == 0` so fullscreen `TouchForwarder` never intercepts touches onto a non-touchable `ScreenOverlayWindow`.
- **`DetectionResultsScreenOverlay.kt`** (`feature/overlay-debugging/.../ui/dialog/live/DetectionResultsScreenOverlay.kt:42-49`):
  - Pass `ScreenOverlay(visible = visible, touchable = false)` (makes both `TryEventMenu` and `TryImageConditionMenu` result borders touch-through).
- **Dry-Run / Cooldown in `ImageEventTry` & `TryEvent*`:**
  - `ScenarioTry.kt:49-66`: `internal class ImageEventTry(..., val event: Event, private val dryRun: Boolean = true)`. When `dryRun == true`, `actions = emptyList()`. When `dryRun == false`, `actions = event.actions.filter { it.canBeTried() }` and `cooldownMs = maxOf(event.cooldownMs, 500L)`.
  - `SmartProcessingRepository.kt:108` & `SmartProcessingRepositoryImpl.kt:196`: `suspend fun tryEvent(context: Context, scenario: Scenario, event: Event, dryRun: Boolean = true)`.
  - `TryElementUseCase.kt:58`: `suspend fun tryEvent(context: Context, scenario: Scenario, event: Event, dryRun: Boolean = true)`.
  - `TryEventUiState.kt:25`: add `val isDryRun: Boolean = true`.
  - `TryEventViewModel.kt:50-95`:
    - Expose `fun toggleDryRun()` (stops active try and relaunches `tryElement.tryEvent(context, args.scenario, args.event, dryRun = newDryRun)` canceling previous job cleanly).
    - **GOTCHA:** In `DebugLiveEventOccurrence.toUiState(context)`, `event.actions` is empty during `dryRun = true`; use `event.actions.ifEmpty { args.event.actions }.toActionItems()` so action icons still render in `TryEventResultPanel` and existing `TryEventViewModelTest` fixtures pass.
    - Update MockK `coVerify` in `TryEventViewModelTest.kt:101` & `TryElementUseCaseTest.kt:97-105` for the 4-arg `tryEvent` signature.
  - `TryEventMenu.kt:115-145`: add `onToggleDryRunClicked: () -> Unit` and a dry-run toggle `OverlayMenuButton` in `OverlayMenuButtonColumn` (strings in `feature/overlay-debugging/src/main/res/values/strings.xml`; reuse existing drawables e.g. `ds_ic_finger` / `ds_ic_cancel` or `ic_action_click` or vector in `feature/overlay-debugging`).

### S1.3 — Issue `#1128` (`±` Sign Toggle) + `DirectDownload` Hardening (`builder-s1-3`)
- **`CoordinateField.kt`** (`feature/overlay-config-smart/.../ui/common/position/CoordinateField.kt:49-133`):
  - Callers: `GesturePositionField.kt:300,306` (`allowNegative = false`), `GestureOffsetDialog.kt:200,207` (`allowNegative = true`, `OffsetFieldsCardWidthTwoPanes = 200.dp`).
  - When `allowNegative == true`, render a compact `±` sign-toggle button beside the field (must fit cleanly inside `200.dp` card width alongside `TextInputWithButtonField`!).
  - **GOTCHA (`TextFieldState` sync):** `rememberSyncedTextFieldState` (`core/common/designsystem/.../TextInputField.kt:129`) only syncs from `value` when `!isFocused`. To toggle sign reliably even while focused, edit `state` directly (`state.edit { ... }`, which notifies `onValueChanged` via `snapshotFlow`) OR `focusManager.clearFocus()` before `onValueChanged(next)`.
  - **Counter-reference guard:** Preserve `CoordinateInputTransformation.isCounterReference()` (`length > 2 && first() == '{' && last() == '}'`); disable or no-op `±` when the field holds a `{counter}` reference.
  - Put new content description strings in `feature/overlay-config-smart/src/main/res/values/strings.xml`.
- **`DirectDownloadModelRemoteDataSource.kt`** (`core/smart/detection-models/src/fDroid/.../text/data/DirectDownloadModelRemoteDataSource.kt:97-155`):
  - `downloadFile` (`:97-127`): set `connectTimeout = 15_000`, `readTimeout = 30_000`, `instanceFollowRedirects = true`, and check `connection.responseCode == HttpURLConnection.HTTP_OK` before reading `inputStream`.
  - `unzip` (`:129-155`): replace unclosed `ZipFile(zipFile).size()` with `ZipFile(zipFile).use { it.size() }`, guard `if (totalEntries <= 0) return false` before `processed * 100 / totalEntries`, and guard blank/`.`/`..` entry names.
  - **Source set GOTCHA:** Place unit tests in `core/smart/detection-models/src/testFDroid/java/...` (same pattern as `src/testPlayStore/...`), NOT `src/test/java/`.

### S1.4 — Android 16 `MediaProjection` & HyperOS Permissions Assistant (`builder-s1-4`)
- **`SettingsDataSource.kt`** (`core/common/settings/.../SettingsDataSource.kt:97-105`) & **`SettingsRepositoryImpl.kt`** (`:57-59`):
  - `defaultForceEntireScreen = Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM` (`35`).
  - Use `defaultForceEntireScreen` as fallback in `isEntireScreenCaptureForced()`, `toggleForceEntireScreenCapture()`, and `SettingsRepositoryImpl._isEntireScreenCaptureForcedFlow.stateIn(..., initialValue = defaultForceEntireScreen)`.
  - Note: Existing `SettingsDataSourceTests` / `SettingsRepositoryImplTests` run on `@Config(sdk = [Build.VERSION_CODES.Q])` (`29 < 35`, default stays `false`); add API 35+ test coverage (`@Config(sdk = [Build.VERSION_CODES.VANILLA_ICE_CREAM])`).
- **`DisplayRecorderImpl.kt`** (`core/common/display/.../DisplayRecorderImpl.kt:99-112`):
  - Change final fallback in `validateScreenCapture()` from `return true` to `return false`. Add tests in `DisplayRecorderTests.kt`.
- **`MediaProjectionProxy.kt`** (`core/common/display/.../MediaProjectionProxy.kt:122-132`):
  - Implement `onCapturedContentVisibilityChanged(isVisible: Boolean)` and `onCapturedContentResize(width: Int, height: Int)` on `MediaProjection.Callback` safely (note: `compileSdk = 37.2`, methods added in API 34 `UPSIDE_DOWN_CAKE`; guard any API 34+ calls inside with `Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE` and validate `width > 0 && height > 0`, logging state without crashing).
- **`PermissionOverlay.kt`** (`core/common/permissions/.../PermissionOverlay.kt:35-49`):
  - Already targets `Settings.ACTION_MANAGE_OVERLAY_PERMISSION` with `"package:${context.packageName}".toUri()`. Wrap with `safeStartActivity` (from `core/common/base/.../extensions/Context.kt:38`) and fall back to `Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_HISTORY)` if the package-scoped intent returns `false`.
- **HyperOS Permissions Assistant & Troubleshooting (`core/common/quality` + `PermissionsScreen` / `PermissionsViewModel`):**
  - Existing helpers in repo:
    - `Context.safeStartActivity(intent: Intent): Boolean` in `core/common/base/.../extensions/Context.kt:38` (catches `ActivityNotFoundException`, `SecurityException`, `Exception`).
    - `XIAOMI_MANUFACTURERS = setOf("xiaomi", "redmi", "poco")` pattern in `core/common/quality/.../ProcessExitReporter.kt:250-253`.
  - Distinguish `"enabled in Settings but stopped/killed by HyperOS"` in `PermissionsViewModel` (do **NOT** touch `ServicePermissionsUseCase.kt`): check `Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)` (matching `flattenToString()` and `flattenToShortString()` of `appComponentsProvider.klickrServiceComponentName`) and/or `AccessibilityManager.getEnabledAccessibilityServiceList`, while `ServicePermissionState(ACCESSIBILITY_SERVICE).isGranted == false`.
  - Direct safe links via `context.safeStartActivity(...)` in `PermissionsScreen` + `AccessibilityTroubleshootingDialogHost`:
    1. **App Details** (`Allow restricted settings`): `Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)`
    2. **Ignore Battery Optimizations**: check `PowerManager.isIgnoringBatteryOptimizations(context.packageName)`. Note: `Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` with `package:$packageName` requires `<uses-permission android:name="android.permission.REQUEST_IGNORE_BATTERY_OPTIMIZATIONS" />` in `smartautoclicker/src/main/AndroidManifest.xml`, falling back to `Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` -> App Details; or open `ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS` directly with App Details fallback.
    3. **HyperOS Autostart**: try `ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity")` -> `Intent("miui.intent.action.OP_AUTO_START")` -> `ComponentName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")` (`putExtra("extra_pkgname", context.packageName)`) -> fallback App Details.

---

## 4. Build, Flavors, Signing & Verification Gotchas

- **Flavors & Test Task Names:** All Phase 1 modules apply `buzbuz.flavour` (`fDroid`, `playStore`), so Gradle tasks are flavored:
  - Unit tests: `testFDroidDebugUnitTest` (e.g. `:core:common:permissions:testFDroidDebugUnitTest`, `:feature:launcher:testFDroidDebugUnitTest`, `:core:common:overlays:testFDroidDebugUnitTest`, `:feature:overlay-debugging:testFDroidDebugUnitTest`, `:core:smart:processing:testFDroidDebugUnitTest`, `:feature:overlay-config-smart:testFDroidDebugUnitTest`, `:core:smart:detection-models:testFDroidDebugUnitTest`, `:core:common:settings:testFDroidDebugUnitTest`, `:core:common:display:testFDroidDebugUnitTest`, `:core:common:quality:testFDroidDebugUnitTest`).
  - Release build: `:smartautoclicker:assembleFDroidRelease -PabiFilters=arm64-v8a`.
- **Signing Config (`smartautoclicker/build.gradle.kts:96-103`, `BuildParametersPlugin.kt:47-61`, `AndroidSigningConvention.kt:28-44`):**
  - Keystore path is hardcoded to `smartautoclicker/smartautoclicker.jks`.
  - Passwords/alias (`signingStorePassword`, `signingKeyAlias`, `signingKeyPassword`) are read ONLY from Gradle `-P` properties or `local.properties` (NOT arbitrary env vars unless exported as `ORG_GRADLE_PROJECT_*` or `-P`).
  - **`.gitignore` warning:** `#*.jks` and `#*.keystore` are commented out in `.gitignore`! Keep any `.jks` untracked (`static_gate.py` `secret-hygiene` fails if `.jks`/`.keystore`/`local.properties` is tracked by git).
- **Pre-existing non-`@DataClass` refs:** `static_gate.py` flags `::` ONLY when passed into `data class` constructors (`PermissionAccessibilityService`, `EventsMoveActions`, `EventsPageActions`, `ForwardTouchesElement`). Compose/Flow method refs on non-data-class functions are safe and out of scope unless inside a `data class`.

---

## 5. Phase 1 Verified & Delivered (`2026-12-28`)

- **Atomic Commits (`mod-5.0.0-beta01`):**
  - `351c14a` `slice(S1.1): fix R8 reflection crash on PermissionAccessibilityService and EventsMoveActions` (5 files)
  - `681cdd9` `slice(S1.2): fix issue #1140 Test Screen Event touch freeze with touch-through overlay and dry-run default` (15 files)
  - `399a697` `slice(S1.3): fix issue #1128 coordinate sign toggle and harden fDroid OCR model download` (5 files)
  - `2a95987` `slice(S1.4): harden Android 16 MediaProjection capture and add HyperOS permissions assistant` (18 files)
- **Verification Gates (all exit code `0`):**
  - `python3 scripts/static_gate.py --mode strict`: `RESULT: PASS` (`0` R8 `::` violations)
  - `testFDroidDebugUnitTest` (10 modified modules): `2472` tests, `0` failures, `0` errors, `0` skipped
  - `lintFDroidDebug` (10 modified modules + `:smartautoclicker`): `0` errors across all 11 modules (`No issues found.` on all 10 modified modules; 1 pre-existing `ChromeOsAbiSupport` warning in `smartautoclicker`)
  - `:smartautoclicker:assembleFDroidRelease -PabiFilters=arm64-v8a`: `BUILD SUCCESSFUL`
  - `python3 scripts/static_gate.py --mode strict --apk smartautoclicker/build/outputs/apk/fDroid/release/smartautoclicker-fDroid-arm64-v8a-release.apk`: `RESULT: PASS` (`zipalign -c -P 16 4` OK, all 6 `.so` libs aligned `>= 0x4000`, `DT_NEEDED` satisfied across 6 `.so` libs, `apksigner verify` V2/V3 verified)
- **Keystore & Delivery:**
  - Local PKCS12 RSA-4096 keystore generated at `/content/klickr-5-mod/keystore/klickr-mod.jks` (config in `keystore.env`, backed up to `/content/drive/MyDrive/Klickr_5_Mod_Backup/keystore/`, zero `.jks` files in git).
  - Signed APK delivered to `/content/klickr-5-mod/out/smartautoclicker-5.0.0-beta01-mod-phase1-fDroid-arm64-v8a-release.apk` and `/content/drive/MyDrive/Klickr_5_Mod_Builds/smartautoclicker-5.0.0-beta01-mod-phase1-fDroid-arm64-v8a-release.apk` (`21592802` bytes / `20.59 MiB`, SHA-256 `aef41379048221863b79492ba614b40f371d896596efa2c3c303bc77fe55e984`).
- **Colab Environment Note for Phases 2–4:**
  - Before `./gradlew`, run `export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` so `jlink --version` stdout prints only `21.0.13.1` without `[warning][os,container]` lines (prevents AGP `JdkImageTransform` parse failure).
  - Prefer `ORG_GRADLE_PROJECT_signingStorePassword` / `ORG_GRADLE_PROJECT_signingKeyAlias` / `ORG_GRADLE_PROJECT_signingKeyPassword` env vars (without `set -x`) when invoking `./gradlew` for release signing so secrets do not appear on process args.

---

## 6. Phase 2 Interface Lock & Scout Findings (Wave 2A)

**Scope:** Phase 2 (`S2.1`–`S2.3`) | **Locks:** `CPP_LOCK=LOCKED`, `SCHEMA_LOCK=LOCKED (DB v29)`, `APP_ID_LOCK=com.buzbuz.smartautoclicker`, `KOTLIN_REFLECT=KEEP`, `FLAVOR_LOCK=fDroid + -PabiFilters=arm64-v8a`
**Single-Gradle-Owner:** Builders MUST NOT run `./gradlew`. Only Wave 2C Verifier runs Gradle & `scripts/static_gate.py`.

### 6.1 Wave 2A Modified & Created Files (Uncommitted for Wave 2B/2C)

**Modified:**
- `settings.gradle.kts` — added scoped JitPack (`com\.github\.MuntashirAkon.*`) and `include(":core:common:adb-auth")`
- `gradle/libs.versions.toml` — added `rikka-shizuku-api` (`13.1.5`), `rikka-shizuku-provider` (`13.1.5`), `muntashirakon-libadb-android` (`5c2acd4a0b`), `bouncycastle-bcpkix` (`1.87`), `conscrypt-android` (`2.10.0`)
- `feature/launcher/build.gradle.kts` — wired `implementation(project(":core:common:adb-auth"))`
- `smartautoclicker/build.gradle.kts` — wired `implementation(project(":core:common:adb-auth"))` + BouncyCastle `META-INF` `packaging.resources.excludes`
- `smartautoclicker/src/main/AndroidManifest.xml` — added `WRITE_SECURE_SETTINGS` (`tools:ignore="ProtectedPermissions"`), `ACCESS_WIFI_STATE`, `CHANGE_WIFI_MULTICAST_STATE` (no duplicate `INTERNET`, `POST_NOTIFICATIONS`, or `ShizukuProvider`)
- `smartautoclicker/proguard-rules.pro` — added R8 keep rules for `rikka.shizuku.**`, `moe.shizuku.**`, `ShizukuShellUserService`, `IShizukuShellService` (`$*`, `android.os.IInterface`), `io.github.muntashirakon.adb.**`, `org.conscrypt.**`, `com.android.org.conscrypt.**`, `org.bouncycastle.**` / `java.security.Provider`, and `AdbPairingNotificationReceiver`
- `HANDOFF.md` *(local-only via `.git/info/exclude`)* — appended this Phase 2 lock section

**Created:**
- `core/common/adb-auth/.gitignore` (`/build`)
- `core/common/adb-auth/build.gradle.kts` (`namespace = "com.buzbuz.smartautoclicker.core.common.adb.auth"`, `buildFeatures.aidl = true`, `buzbuz.androidLibrary`, `buzbuz.androidUnitTest`, `buzbuz.flavour`, `buzbuz.hilt`)
- `core/common/adb-auth/src/main/AndroidManifest.xml` (empty `<manifest />` placeholder; receiver added by `builder-s2-3`)
- `core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/domain/PrivilegeGrantResult.kt`
- `core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/domain/ShizukuPrivilegeGranter.kt`
- `core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/domain/WirelessPairingState.kt`
- `core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/domain/WirelessAdbPrivilegeGranter.kt`

### 6.2 Locked FQCNs & Domain Contracts for Wave 2B

**Shared Domain Contracts (`com.buzbuz.smartautoclicker.core.common.adb.auth.domain`):**
- `PrivilegeGrantResult` (sealed interface):
  - `Success(val stdout: String = "", val stderr: String = "", val exitCode: Int = 0)`
  - `ShizukuNotInstalled`, `ShizukuNotRunning`, `ShizukuPermissionDenied`, `NotificationPermissionDenied`
  - `HyperOsSecurityBlocked(val guidance: String, val stdout: String = "", val stderr: String = "", val exitCode: Int? = null)`
  - `Failed(val message: String, val stdout: String = "", val stderr: String = "", val exitCode: Int? = null)`
- `ShizukuStatus` (enum): `NOT_INSTALLED`, `NOT_RUNNING`, `PERMISSION_REQUIRED`, `READY`
- `ShizukuPrivilegeGranter`:
  - `val status: StateFlow<ShizukuStatus>`
  - `fun refreshStatus(): ShizukuStatus`
  - `fun isAvailable(): Boolean`
  - `fun hasPermission(): Boolean`
  - `suspend fun grantPrivileges(): PrivilegeGrantResult`
  - `fun openShizuku(): Boolean`
- `WirelessPairingState` (sealed interface):
  - `Idle`, `NeedsNotificationPermission`, `Discovering`
  - `AwaitingPairCode(val host: String, val port: Int)`
  - `Pairing(val host: String, val port: Int)`
  - `Connecting(val host: String? = null, val port: Int? = null)`
  - `Granting`
  - `Succeeded(val result: PrivilegeGrantResult.Success)`
  - `Failed(val result: PrivilegeGrantResult, val message: String, val hyperOsGuidance: String? = null)`
- `WirelessAdbPrivilegeGranter`:
  - `val state: StateFlow<WirelessPairingState>`
  - `fun startPairingFlow()`
  - `fun stopPairingFlow()`
  - `suspend fun pairAndGrant(pairCode: String, pairingPortOverride: Int? = null): PrivilegeGrantResult`
  - `suspend fun grantWithPairedConnection(): PrivilegeGrantResult`
  - `fun openWirelessDebuggingSettings(): Boolean`
  - `fun openNotificationSettings(): Boolean`
  - `fun resetState()`

**Locked Implementation & Hilt Module FQCNs (Wave 2B):**
- `S2.2`:
  - `core/common/adb-auth/src/main/aidl/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/IShizukuShellService.aidl` -> `com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.IShizukuShellService` (`Bundle runCommand(String command);` and `void destroy();`)
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuShellUserService` (extends `IShizukuShellService.Stub`)
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuPrivilegeGranterImpl`
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.shizuku.ShizukuAuthModule` (`@Module @InstallIn(SingletonComponent::class)`)
- `S2.3`:
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.wireless.AdbPairingNotificationReceiver` (`android:exported="false"`)
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.wireless.WirelessAdbPrivilegeGranterImpl`
  - `com.buzbuz.smartautoclicker.core.common.adb.auth.wireless.WirelessAuthModule` (`@Module @InstallIn(SingletonComponent::class)`)

### 6.3 Disjoint File Ownership Map (Wave 2B Parallel Builders)

| Builder | Owned Main / Manifest / Resource Files | Owned Test Files |
| :--- | :--- | :--- |
| `builder-s2-1` | `core/common/permissions/src/main/java/.../domain/AutoAccessibilityEnabler.kt` (new)<br>`core/common/settings/src/main/java/.../domain/SettingsRepository.kt`<br>`core/common/settings/src/main/java/.../engine/data/SettingsDataSource.kt`<br>`core/common/settings/src/main/java/.../engine/SettingsRepositoryImpl.kt`<br>`feature/launcher/src/main/java/.../ui/settings/SettingsUiState.kt`<br>`feature/launcher/src/main/java/.../ui/settings/SettingsViewModel.kt`<br>`feature/launcher/src/main/java/.../ui/settings/SettingsScreen.kt`<br>`feature/launcher/src/main/res/values/strings.xml`<br>`smartautoclicker/src/main/java/.../scenarios/ScenarioActivity.kt`<br>`smartautoclicker/src/main/java/.../scenarios/viewmodel/ScenarioViewModel.kt`<br>`feature/quick-settings-tile/src/main/java/.../ui/QSTileLauncherViewModel.kt` | `core/common/permissions/src/test/java/.../domain/AutoAccessibilityEnablerTest.kt` (new)<br>`core/common/settings/src/test/java/.../SettingsDataSourceTests.kt`<br>`core/common/settings/src/test/java/.../SettingsRepositoryImplTests.kt`<br>`feature/launcher/src/test/java/.../ui/settings/SettingsViewModelTest.kt`<br>`feature/quick-settings-tile/src/test/java/.../ui/QSTileLauncherViewModelTest.kt` |
| `builder-s2-2` | `core/common/adb-auth/src/main/aidl/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/IShizukuShellService.aidl` (new)<br>`core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/ShizukuShellUserService.kt` (new)<br>`core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/ShizukuPrivilegeGranterImpl.kt` (new)<br>`core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/ShizukuAuthModule.kt` (new) | `core/common/adb-auth/src/test/java/com/buzbuz/smartautoclicker/core/common/adb/auth/shizuku/**` (new) |
| `builder-s2-3` | `core/common/adb-auth/src/main/AndroidManifest.xml`<br>`core/common/adb-auth/src/main/java/com/buzbuz/smartautoclicker/core/common/adb/auth/wireless/**` (`AdbPairingNotificationReceiver.kt`, `WirelessAdbPrivilegeGranterImpl.kt`, `WirelessAuthModule.kt`, key/NSD helpers)<br>`core/common/adb-auth/src/main/res/values/strings.xml` (only if notification strings needed; mark all English-only strings `translatable="false"`) | `core/common/adb-auth/src/test/java/com/buzbuz/smartautoclicker/core/common/adb/auth/wireless/**` (new) |

### 6.4 Exact Line Context & Critical Gotchas for Wave 2B

- **For `builder-s2-1` (Auto-Accessibility, `aShell You`, Settings UI):**
  1. **`AppComponentsProvider` & `Context.safeStartActivity`:**
     - `core/common/base/.../data/AppComponentsManager.kt:23-29`: `appComponentsProvider.klickrServiceComponentName`.
     - `core/common/base/.../extensions/Context.kt:38-50`: `context.safeStartActivity(intent)`.
     - **GOTCHA (`SystemIntents.kt:36-41`):** `getNotificationSettingsIntent()` hardcodes `"com.buzbuz.smartautoclicker"` (breaks `.debug` flavor); always pass `context.packageName` for package-scoped intents/commands.
  2. **Append-Only Engine (`AutoAccessibilityEnabler` in `:core:common:permissions`):**
     - Reuse the matching logic pattern in `DeviceReliabilityAssistant.kt:52-61` (read `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES`, split by `:`, trim, check BOTH `componentName.flattenToString()` AND `componentName.flattenToShortString()`).
     - Append `componentName.flattenToString()` ONLY if absent (never wipe other services), write `ENABLED_ACCESSIBILITY_SERVICES`, then set `Settings.Secure.ACCESSIBILITY_ENABLED = 1`.
     - Catch `SecurityException` explicitly (HyperOS blocks `WRITE_SECURE_SETTINGS` or throws when `USB debugging (Security settings)` is OFF) and surface structured status/guidance.
     - Note `core/common/permissions/build.gradle.kts` already depends on `:core:common:base`; `@Singleton class AutoAccessibilityEnabler @Inject constructor(...)` works in `SettingsViewModel`, `ScenarioViewModel`, and `QSTileLauncherViewModel` without extra module deps.
  3. **Settings DataStore (`:core:common:settings`):**
     - `SettingsDataSource.kt:44-135`, `SettingsRepository.kt:22-65`, `SettingsRepositoryImpl.kt:40-152`.
     - **TEST GOTCHA:** `SettingsDataSourceTests.kt:116-127` and `SettingsRepositoryImplTests.kt:48-61` explicitly mock every `Flow` getter on `SettingsDataSource` (because `SettingsRepositoryImpl` eagerly creates `StateFlow`s with `SharingStarted.Eagerly`). Update both test files when adding the Auto-Accessibility DataStore preference!
  4. **Settings UI (`feature/launcher`):**
     - `SettingsUiState.kt:27-84`, `SettingsViewModel.kt:52-189`, `SettingsScreen.kt:67-263`, `feature/launcher/src/main/res/values/strings.xml:1-137`.
     - DesignSystem components ready to reuse: `SwitchField`, `SelectorField`, `DataDisplayField`, `SectionHeader`, `ContentCard`, `LoadableButton`, `OutlinedLoadableButton`, `IconTextButton`.
     - Copyable `aShell You` / ADB commands (using `context.packageName`):
       - `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`
       - `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`
       - `appops set <pkg> RUN_ANY_IN_BACKGROUND allow`
     - Show live `WRITE_SECURE_SETTINGS` grant status (`checkSelfPermission`), manual "Reconnect Now" button, Shizuku status/one-tap action (`shizukuGranter.status` + `grantPrivileges()`), Wireless Debugging pairing/grant controls (`wirelessGranter.state` + `startPairingFlow()` / `stopPairingFlow()` / `pairAndGrant()` / `grantWithPairedConnection()` / `openWirelessDebuggingSettings()`), and HyperOS `SecurityException` guidance (`USB debugging (Security settings)` + reboot). When `WirelessPairingState.NeedsNotificationPermission` occurs, guide/launch notification permission or `wirelessGranter.openNotificationSettings()`.
     - **I18N GOTCHA:** Every new string in `values/strings.xml` MUST include `translatable="false"`.
     - **TEST GOTCHA:** `SettingsViewModelTest.kt:114-126` asserts the exact list of `SettingsSwitch.entries` if you add an enum value to `SettingsSwitch`, and `SettingsScreen.kt:238` (`SettingsPreview`) constructs `SettingsUiState(...)` directly.
     - **R8 GOTCHA:** NEVER pass `::` callable references into any `data class`.
  5. **`ScenarioActivity` / `ScenarioViewModel` & `QSTileLauncherViewModel`:**
     - `ScenarioActivity.kt:101-104` (`onResume()`) & `ScenarioViewModel.kt:44-98`: when Auto-Accessibility is enabled and `!serviceConnection.isServiceStarted()`, trigger `autoAccessibilityEnabler` on resume.
     - `QSTileLauncherViewModel.kt:71-78` (`startPermissionFlow`): trigger `autoAccessibilityEnabler` before `requestServicePermissions` when enabled and `!qsTileRepository.isAccessibilityServiceStarted()`.
     - **QS-TILE TEST GOTCHA:** `feature/quick-settings-tile/build.gradle.kts:31` sets `testOptions.unitTests.isIncludeAndroidResources = false` — NEVER rely on Robolectric Android resources in QS-tile unit tests, and keep `QSTileLauncherViewModelTest.kt:71-147` synchronous permission flow behavior intact when auto-accessibility is disabled or mocked relaxed.

- **For `builder-s2-2` (`Shizuku 13.1.5` + AIDL):**
  1. Do NOT redeclare `ShizukuProvider` in any `AndroidManifest.xml` (already merged from `dev.rikka.shizuku:provider:13.1.5`).
  2. Do NOT declare `ShizukuShellUserService` as an Android `<service>` in `AndroidManifest.xml`; Shizuku instantiates it reflectively via `UserServiceArgs(ComponentName(context.packageName, ShizukuShellUserService::class.java.name)).daemon(false).processNameSuffix("shizuku_grant").tag("klickr_shizuku_grant").version(1)`.
  3. Provide a no-arg constructor on `ShizukuShellUserService` (`constructor() : super()`). Execute commands via `ProcessBuilder` / `Runtime.getRuntime().exec`, drain streams safely without deadlocking, return `Bundle` (`exitCode`, `stdout`, `stderr`), and `exitProcess(0)` in `destroy()`.
  4. NEVER use `Shizuku.newProcess`. Run the 3 commands using `context.packageName`: `pm grant <pkg> android.permission.WRITE_SECURE_SETTINGS`, `appops set <pkg> ACCESS_RESTRICTED_SETTINGS allow`, `appops set <pkg> RUN_ANY_IN_BACKGROUND allow`.
  5. Handle Shizuku not installed (`PackageManager`), binder dead (`!Shizuku.pingBinder()`), permission denied (`Shizuku.requestPermission`), and `SecurityException` / `GRANT_RUNTIME_PERMISSIONS` / `Permission denial` outputs cleanly -> `PrivilegeGrantResult`. Wrap `Shizuku.*` calls safely in `try/catch` so Robolectric tests do not crash when binder is absent, and ALWAYS `unbindUserService` in `finally`.

- **For `builder-s2-3` (`Wireless Debugging` + `libadb-android:5c2acd4a0b` + `conscrypt-android:2.10.0`):**
  1. **Primary pin active:** `com.github.MuntashirAkon:libadb-android:5c2acd4a0b` + `org.bouncycastle:bcpkix-jdk15to18:1.87` + `org.conscrypt:conscrypt-android:2.10.0`.
  2. **Fallback policy (Verifier Wave 2C ONLY):** ONLY if JitPack fails to build `5c2acd4a0b` in Wave 2C, fall back to `libadb-android:3.1.1` + `bcpkix-jdk15to18:1.81` and verify `0x4000` (`16 KB`) ELF alignment on `spake2-android`'s `.so` in addition to `libconscrypt_jni.so`.
  3. Install `Conscrypt.newProvider()` safely (`try/catch Throwable` so Robolectric JVM unit tests do not fail on native JNI load).
  4. Notification & `RemoteInput` safety (Android 13–16):
     - Create dedicated `NotificationChannel` (`NotificationManagerCompat`) and use notification ID `2001` (distinct from `NotificationIds` in `:core:common:base`).
     - Check `POST_NOTIFICATIONS` runtime permission + `areNotificationsEnabled()` AND catch `SecurityException` on `notify(...)` -> `WirelessPairingState.NeedsNotificationPermission` / `PrivilegeGrantResult.NotificationPermissionDenied`.
     - In `openNotificationSettings()`, build `Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)` (NOT `SystemIntents.getNotificationSettingsIntent()`, which hardcodes release package name) with `ACTION_APPLICATION_DETAILS_SETTINGS` fallback.
     - Build `RemoteInput` `PendingIntent` with `PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE` and an **explicit** `Intent(context, AdbPairingNotificationReceiver::class.java)`.
     - Declare `<application><receiver android:name=".wireless.AdbPairingNotificationReceiver" android:exported="false" /></application>` in `core/common/adb-auth/src/main/AndroidManifest.xml`.
     - Inside `AdbPairingNotificationReceiver.onReceive(...)`, ALWAYS call `goAsync()`, run work on `Dispatchers.IO` (NEVER network on main thread), and call `pendingResult.finish()` in `finally`.
  5. Discover `_adb-tls-pairing._tcp` / `_adb-tls-connect._tcp` via `NsdManager`, persist RSA keypair + X.509 cert via BouncyCastle (`bcpkix-jdk15to18`) for `AbsAdbConnectionManager`, run the 3 grant commands using `context.packageName`, and surface HyperOS `SecurityException` guidance (`USB debugging (Security settings)` + reboot) in `PrivilegeGrantResult.HyperOsSecurityBlocked` & `WirelessPairingState.Failed`.
  6. Add `translatable="false"` on any English-only string placed in `core/common/adb-auth/src/main/res/values/strings.xml`.

- **Static Gate Reminder (Wave 2C Verifier):**
  - `python3 scripts/static_gate.py --mode strict` checks `agents-budget`, `cpp-lock`, `schema-lock`, `app-id-lock`, `conscrypt-version` (`>= 2.8.0`), `secret-hygiene`, and `r8-callable-ref` (`0` `::` in `data class` constructors).
  - Phase 2 release gate must also pass `--apk <signed-apk>` verifying `zipalign -P 16`, `0x4000` alignment on ALL `.so` (including `libconscrypt_jni.so`), `DT_NEEDED`, and `apksigner verify`.

---

## 7. Phase 2 Verified & Delivered (`2026-12-28`)

- **Atomic Commits (`mod-5.0.0-beta01`):**
  - `3746e9d` `slice(S2.1): add append-only auto-accessibility enabler, aShell You UX, and reconnect hooks` (`18` files)
  - `e055ef0` `slice(S2.2): add Shizuku 13.1.5 UserService AIDL privilege granter and shared adb-auth module` (`17` files)
  - `36d43f7` `slice(S2.3): add built-in wireless ADB pairing with libadb, Conscrypt 2.10.0, and RemoteInput` (`16` files, including `AndroidUnitTestConventionPlugin.kt` excluding `org.conscrypt:conscrypt-android` from `*UnitTestRuntimeClasspath` only so Robolectric's desktop `conscrypt-openjdk-uber` runs cleanly on JVM)
- **Dependency Pin Status:**
  - Primary pin `com.github.MuntashirAkon:libadb-android:5c2acd4a0b` + `org.bouncycastle:bcpkix-jdk15to18:1.87` + `org.conscrypt:conscrypt-android:2.10.0` resolved and compiled cleanly (fallback `3.1.1` NOT triggered; zero `libspake2.so` or Shizuku `.so` files).
- **Verification Gates (all exit code `0`):**
  - `python3 scripts/static_gate.py --mode strict`: `RESULT: PASS` (`0` R8 `::` violations)
  - `testFDroidDebugUnitTest` (6 modules): `433` tests, `0` failures, `0` errors, `0` skipped (`core:common:adb-auth` `42`, `core:common:permissions` `74`, `core:common:settings` `22`, `feature:launcher` `199`, `feature:quick-settings-tile` `51`, `smartautoclicker` `45`)
  - `lintFDroidDebug` (6 modules): `0` errors across all 6 modules (`adb-auth` `0` err / `5` warn, `permissions` `0`/`0`, `settings` `0`/`0`, `launcher` `0`/`3` warn, `quick-settings-tile` `0`/`0`, `smartautoclicker` `0`/`4` warn)
  - `:smartautoclicker:assembleFDroidRelease -PabiFilters=arm64-v8a`: `BUILD SUCCESSFUL`
  - `python3 scripts/static_gate.py --mode strict --apk smartautoclicker/build/outputs/apk/fDroid/release/smartautoclicker-fDroid-arm64-v8a-release.apk`: `RESULT: PASS` (`zipalign -c -P 16 4` OK, `7/7` `.so` libs aligned `0x4000`, `DT_NEEDED` satisfied across `7` `.so` libs, `apksigner verify` V2 verified)
- **Note for Phases 3–4 R8 Build Speed:**
  - Broad `-keep class org.bouncycastle.** { *; }` + `-Xmx2048M` in `gradle.properties` caused `minifyFDroidReleaseWithR8` to take ~40–50 minutes; if Phase 3 R8 builds are slow, tighten BouncyCastle R8 keeps or increase daemon heap cleanly if Colab RAM allows.
- **Delivery:**
  - Signed APK delivered to `/content/klickr-5-mod/out/smartautoclicker-5.0.0-beta01-mod-phase2-fDroid-arm64-v8a-release.apk` and `/content/drive/MyDrive/Klickr_5_Mod_Builds/smartautoclicker-5.0.0-beta01-mod-phase2-fDroid-arm64-v8a-release.apk` (`27586655` bytes / `26.31 MB`, SHA-256 `281dea66002112fda93fb6c4186c3673bf8565aa738287dd545af04c8094f3b4`).

---

## 8. Phase 3 Wave 3A Verified (`2026-12-28`)

- **Branch:** `mod-5.0.0-beta01`
- **Atomic Commits:**
  - `2d6f284` `chore(phase3): lock Wave 3A DataStore keys and engine interfaces` (`12` files)
  - `c0dc8b3` `slice(S3.1): add frameGenerationId, ScalingManager 16/64 align, and Adaptive FPS helpers` (`11` files)
  - `1053a49` `slice(S3.2): add Humanizer (Gaussian/percent/Bezier) and UserTouchWatcher grace pause` (`19` files)
  - `1f07480` `slice(S3.3): add FreezeWatchdog, StepConfirmGuard, SafetyGuard, and CounterCheckpointCoordinator` (`11` files)
  - Integration commit (this commit): `chore(phase3): integrate Wave 3A into ScenarioProcessor and DetectorEngine` (`ProcessingState.kt`, `ScenarioProcessor.kt`, `DetectorEngine.kt`, `DetectorEngineBitmapCacheTests.kt`, `DetectorEngineDetectionOrientationTests.kt`, `ScenarioProcessorReliabilityTests.kt`, `DetectorEngineAdaptiveFpsTests.kt`, `TASK.md`, `HANDOFF.md`)
- **Summary:**
  - **S3.1:** Added monotonic `frameGenerationId` on `ImageReaderProxy`/`DisplayRecorderImpl`, row-stride `16`/`64` width alignment with independent X/Y ratios (`alignWidthToRowStride = true`), `FrameDirtyTracker`, and `AdaptiveFpsController`.
  - **S3.2:** Added `HumanizerConfig` (Box-Muller Gaussian XY, `%` duration/pause jitter, guarded Quadratic Bezier swipes) preserving legacy defaults and continued-stroke continuity; added `UserTouchWatcher` dual-filtered grace pause (`OWN_GESTURE_WINDOW_MS = 80L`) with `GestureExecutor` lifecycle gating.
  - **S3.3:** Added `FreezeWatchdog` (zero-alloc `16x16` FNV-1a grid hash + alert/recovery/pause), `StepConfirmGuard`, `SafetyGuard`, `CounterCheckpointCoordinator`, and `CountersState`/`ActionExecutor` hooks (`humanizerConfig`, `shouldAbortChain`, `initialValues`, `onCounterChanged`).
  - **Integration:** Wired S3.1–S3.3 into `ProcessingState`, `ScenarioProcessor` (backward-compatible default params; always ticks `FreezeWatchdog` before `FrameDirtyTracker` skip; `StepConfirmGuard` handles mixed parenthesized trigger+screen conditions and swaps `ImageDetector` bitmaps safely; `SafetyGuard` checks pre-pass, `shouldAbortChain`, and post-action), and `DetectorEngine` (constructor unchanged; added `@VisibleForTesting` `monotonicNanos`/`uptimeMillis` hooks and `else { yield() }` for cooperative cancellation when frame processing exceeds target interval; applies touch-grace watcher after `ScenarioProcessor` init because `ActionExecutor.init` calls `resetState()`).
- **Deferred Notes:**
  - `VIBRATE` permission was not added in Wave 3A; alerts reuse `AndroidActionExecutor.postNotification` with `NotificationManager.IMPORTANCE_HIGH`.
  - `assembleFDroidRelease -PabiFilters=arm64-v8a` and `:smartautoclicker:lintFDroidDebug` are deferred to Wave 3B / GitHub Actions `build-mod-release.yml` (Mode A Remote Agents).
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429` on this VM; `@verifier` used a scratch Gradle `--init-script` redirecting Maven Central to Google's mirror (`https://maven-central.storage-download.googleapis.com/maven2/`) without modifying any repository config files.
- **Verification Gates (all exit code `0`):**
  - `python3 scripts/static_gate.py --mode strict`: `RESULT: PASS` (`0` R8 `::` violations)
  - Compile-first (`-PabiFilters=arm64-v8a`, `settings`, `display`, `actions`, `processing`, `dumb`): `BUILD SUCCESSFUL`
  - Unit tests (`-PabiFilters=arm64-v8a`, 44 suites): **`648` tests, `0` failures, `0` errors, `0` skipped** (`core:common:settings` `35`, `core:common:display` `50`, `core:common:actions` `147`, `core:smart:processing` `400`, `core:dumb` `16`)
- **Next Step:** Wave 3B (`S3.4–S3.6` Landscape Mini-HUD, Live Group Switcher / ring-buffer log, Launcher & Backup M3 polish), then Phase 3 release gate via GitHub Actions `build-mod-release.yml`.

---

## 9. Phase 3 Wave 3B & Settings UI Verified (`2026-12-28`)

- **Branch:** `mod-5.0.0-beta01`
- **Atomic Commits:**
  - `e89c088` `chore(phase3): lock Wave 3B DataStore keys and live diagnostic hooks` (`16` files)
  - `cfd581d` `slice(S3.4): add landscape horizontal pill, translucent Mini-HUD, and touch-through debug panel` (`7` files)
  - `1e8976a` `slice(S3.5): add live quick event group switcher and 30-entry ring-buffer diagnostic log` (`7` files)
  - `4e84506` `slice(S3.6): polish launcher scenarios with pins, tags, durations, and backup metadata` (`24` files)
  - `024b211` `feat(settings): expose Wave 3A engine and reliability controls` (`5` files)
  - Docs commit: `chore(phase3): mark Wave 3B complete in TASK.md and HANDOFF.md` (`TASK.md`, `HANDOFF.md`)
- **Summary:**
  - **S3.4:** Added compact Landscape horizontal pill layout (`OverlayMenuButtonRow`), edge-pinned collapsible translucent `Mini-HUD` (`alpha 0.35`, live pulse dot, pinned counter badge, FPS, tap play/pause, long-press expand), and touch-through `LiveDebuggingPanel` on `ScreenOverlay(touchable = false)` (`FLAG_NOT_TOUCHABLE`, Issue `#944`), keeping `Modifier.tutorialMonitored` intact.
  - **S3.5:** Added live `Quick Event Group Switcher` sheet from the floating menu (toggles any `EventGroup` mid-run without stopping `MediaProjection`) and bounded 30-entry ring-buffer diagnostic log showing condition name, actual confidence vs threshold, and duration.
  - **S3.6:** Polished Launcher `Scenarios` with DataStore-backed pins, tags, computed durations, group/event counts, and placeholder creation dialog (no literal `"Default name"` pre-fill); added last-backup timestamp and estimated export size metadata to `Backup` UI without altering backup JSON schema or `libs.kotlin.reflect`.
  - **Wave 3A Settings UI:** Added `Engine & Reliability` section (`20` chars `<= 28`) wiring all 6 Wave 3A `SettingsRepository` APIs (`Adaptive FPS`, `Humanizer`, `Touch Grace Pause`, `Freeze Watchdog`, `Step-Confirm`, `Safety / Coin-Guard`) with safe parsing/clamping and preserved `bezierCurvatureRatio`/`recoveryGroupId`. Per-scenario Persistent Counters picker intentionally deferred.
- **Verification Gates (all exit code `0`, `-PabiFilters=arm64-v8a`):**
  - `python3 scripts/static_gate.py --mode strict`: `RESULT: PASS` (`0` R8 `::` violations)
  - `values/strings.xml`: `80/80` new `<string>` entries marked `translatable="false"` (`40` Wave 1 + `40` Wave 2)
  - Compile-first: `settings`, `processing`, `navigation`, `designsystem`, `overlays`, `overlay-config-smart`, `overlay-debugging`, `backup`, `launcher`, `smartautoclicker` `compileFDroidDebugKotlin` exit `0`
  - Unit tests (`197` suites): **`2542` tests, `0` failures, `0` errors, `0` skipped** (`core:common:settings` `43`, `core:smart:processing` `406`, `core:common:designsystem` `34`, `core:common:overlays` `162`, `feature:overlay-config-smart` `1516`, `feature:overlay-debugging` `100`, `feature:backup` `57`, `feature:launcher` `224`)
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429`; `@verifier-3b` used a temporary `/tmp/maven-mirror.init.gradle` redirecting Maven Central to Google's mirror (`https://maven-central.storage-download.googleapis.com/maven2/`) without modifying repo files.
- **Next Step (Phase 3 Release Gate — Mode A Remote Agents):**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` (`workflow_dispatch`, `cpp_unlocked=false`) for signed `assembleFDroidRelease -PabiFilters=arm64-v8a`, `:smartautoclicker:lintFDroidDebug`, and `static_gate.py --mode strict --apk`; keep `CPP_LOCK=LOCKED` until Phase 3 APK is verified.

---

## 10. Phase 4 Native C++ Turbo & Finalization Verified (`2026-12-29`)

- **Branch:** `mod-5.0.0-beta01`
- **Atomic Commits:**
  - `fb9c788` `slice(S4.1): upgrade OpenCV 4.14.0, NCNN 20261020, and unlock NEON/FP16/OpenMP` (`4` files)
  - `9d8a221` `slice(S4.2): optimize HSV ROI crop, HSV ColorMatcher, Digits-Only OCR, and OCR throttle` (`11` files)
  - `f01a9a1` `feat(phase4): add VIBRATE permission and Mini-HUD pinned counter setting` (`6` files)
  - Docs commit: `chore(phase4): mark S4.1-S4.2 complete in TASK.md and HANDOFF.md` (`TASK.md`, `HANDOFF.md`)
- **S4.1 Native Toolchain, HAL & OpenMP Verification:**
  - **OpenCV `4.14.0`** (`core/smart/detection/src/release/opencv/version.txt` = `4.14.0`): `CV_DISABLE_OPTIMIZATION=OFF`, `WITH_OPENMP=OFF` (`Parallel framework: none`), `WITH_CAROTENE=ON`, `WITH_KLEIDICV=ON`, `HAVE_KLEIDICV=ON`, `OpenCV_USED_HAL=carotene (ver 0.0.1);KleidiCV (ver 26.03)` (KleidiCV `26.03` downloaded & built `libkleidicv*.a`; `-DWITH_KLEIDICV=OFF` NOT needed); Baseline `NEON FP16`, Dispatched `NEON_DOTPROD NEON_FP16 NEON_BF16`.
  - **NCNN `20261020`** (`core/smart/detection/src/release/ncnn/version.txt` = `20261020`): `NCNN_OPENMP=ON`, `OpenMP_SPECTEST_CXX_=TRUE` (`850` `__kmpc_*`/`omp_*` symbols statically linked into `libncnn.so` via `-fopenmp -static-openmp`), `NCNN_ARM82=ON`, `NCNN_ARM82DOT=ON`, `NCNN_ARM82FP16FML=ON`, `NCNN_INT8=OFF`, FP16 enabled via `NCNN_ARM82=1` (`NCNN_FP16:UNINITIALIZED=ON`), `TextDetector::init` & `AlphabetRecognizer::loadModel` set `opt.num_threads = 2`, `opt.use_packing_layout = true`, `opt.lightmode = true`, `opt.use_fp16_packed = true`, `opt.use_fp16_storage = true`, `opt.use_fp16_arithmetic = true`.
- **S4.2 & S4.3 Summary:**
  - **S4.2:** `ScreenImage::cropHsv` crops RGBA ROI before converting to HSV (zero full-frame HSV allocation when `hsvValid == false`); `ColorMatcher::matchColorHsv` adds per-pixel HSV tolerance (`HsvTolerance`) while preserving legacy RGB `matchColor(...)`; `TextRecognizer::decode` threads `digitsOnly` (`0123456789:+-.,` + CTC blank) for `TextMatcher::matchNumber` only; `ConditionsVerifier` + `ScenarioProcessor` (`DEFAULT_OCR_MIN_INTERVAL_MS = 500L`) throttle repeated native OCR and call `clearOcrCache()` on scenario start/end, rotation, reset, post-action execution, and inside `StepConfirmGuard` (`awaitStepCleared`).
  - **S4.3:** Added `android.permission.VIBRATE` in `smartautoclicker/src/main/AndroidManifest.xml` and wired `Mini-HUD pinned counter` setting in Launcher `Settings` (`values/strings.xml` entries marked `translatable="false"`, zero `::` in any `data class`).
- **Native AAR & ELF 16 KB / `DT_NEEDED` Audit (`:core:smart:detection:assembleFDroidRelease`):**
  - AAR: `core/smart/detection/build/outputs/aar/detection-fDroid-release.aar` (`6139045` bytes, `sha256=9427b810a20ddb2f5fc25201932468689623ed7747d0d4c89c31aae99b6cf261`).
  - `readelf -lW`: All `4` `.so` libs (`libncnn.so`, `libopencv_core.so`, `libopencv_imgproc.so`, `libsmartautoclicker.so`) have all `LOAD` segments aligned `0x4000` (`16384`).
  - `readelf -d`: Zero `libomp.so` or `libc++_shared.so` in `DT_NEEDED` across all `4` `.so` libs; every dependency is Android system (`libandroid.so`, `libjnigraphics.so`, `liblog.so`, `libm.so`, `libdl.so`, `libc.so`, `libz.so`) or packaged in `arm64-v8a/`.
- **Verification Gates (all exit code `0`, `-PabiFilters=arm64-v8a`):**
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: `RESULT: PASS`
  - Compile-first (`compileFDroidDebugKotlin` on `:core:smart:processing`, `:feature:launcher`, `:smartautoclicker`): `BUILD SUCCESSFUL`
  - Unit tests: `:core:smart:processing` (`25` suites, `415` tests, `0` failures, `0` errors, `0` skipped), `:feature:launcher` (`18` suites, `226` tests, `0` failures, `0` errors, `0` skipped), `:core:smart:detection:testFDroidDebugUnitTest` (`NO-SOURCE` expected).
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429`; `@verifier` worked around it using scratch `/tmp/maven-mirror.init.gradle` redirecting Maven Central to `https://maven-central.storage-download.googleapis.com/maven2/` (removed before final push).
- **Next Step:**
  - Commit Arabic `values-ar/` localization separately, then trigger GitHub Actions `.github/workflows/build-mod-release.yml` with `cpp_unlocked=true` to produce the signed `arm64-v8a` release APK and run `static_gate.py --mode strict --cpp-unlocked --apk`.


---

## 11. Arabic Localization (`values-ar/`) & Final Pre-Release Audit (2026-12-29)

- **Branch:** `mod-5.0.0-beta01` (base `d97be17`)
- **Atomic Commits:**
  - `5b089f8` `fix(phase4): correct helper_mini_hud_pinned_counter copy` (`1` file)
  - `a5ce20d` `i18n(ar): translate Phase 1-4 mod strings to values-ar` (`6` files, incl. new `core/common/adb-auth/src/main/res/values-ar/strings.xml`)
- **Arabic Translation Counts (`158` entries total):**
  - `core/common/adb-auth`: `13` (new file)
  - `core/common/quality`: `13`
  - `feature/backup`: `6`
  - `feature/launcher`: `102` (`list_header_settings_engine_reliability` = `المحرك والموثوقية`, `17` chars)
  - `feature/overlay-config-smart`: `8`
  - `feature/overlay-debugging`: `16`
  - Added `xmlns:tools="http://schemas.android.com/tools"` + `tools:ignore="ExtraTranslation"` on all `158` added entries; `translatable="false"` untouched on default `values/strings.xml`.
- **Audit Result (`bc98a4e..d97be17` + `rememberSyncedTextFieldState`):**
  - `rememberSyncedTextFieldState` + `.trim()` (`setMiniHudPinnedCounterName`, `setSafetyGuardWatchedCounterName`): NOT defective — while focused, `LaunchedEffect(value, isFocused)` guards `setTextAndPlaceCursorAtEnd` with `!isFocused`, so trailing spaces are not swallowed when typing multi-word names like `"Coins Earned"` (trimmed on blur). Minor non-bug: redundant `dataStore.edit` on repeated/trailing spaces and brief async stale-value flash if blurred before DataStore re-emits.
  - Copy fix applied: `helper_mini_hud_pinned_counter` (EN & AR) updated from `"Leave blank to hide."` to `"Leave blank to show the first active counter."` matching `MainMenuModel.kt:276-290` (`formatMiniHudCounterText`).
  - Informational C++ notes (NO C++ edits made): `text_recognizer.cpp:31` allows `':'` in `isDigitWhitelistToken` while `TextMatcher::isNumber` (`text_matcher.cpp:254-270`) rejects `':'`; `ColorMatcher::matchColorHsv` (`color_matcher.cpp:105,108`) clamps `NaN` `minMatchedRatio` to `0.0` (currently unwired; `detector.cpp:83` calls legacy RGB `matchColor`).
  - Verified clean: `0` `::` inside `data class` constructors, `VIBRATE` declared once, native C++ configs/locks intact, OCR throttle cache invalidation & `cropHsv` clean.
  - Scope confirmed: ONLY those `6` modules have new strings in `ea4d2be..HEAD`.
- **Verification Gates (all exit `0`, `-PabiFilters=arm64-v8a`, `/tmp/maven-mirror.init.gradle` used for Maven HTTP `429` and deleted):**
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: `RESULT: PASS`
  - Python `ElementTree` XML validation + duplicate/placeholder checks: `PASS` across all `7` XML files
  - Compile-first `compileFDroidDebugKotlin` (`adb-auth`, `quality`, `backup`, `overlay-config-smart`, `overlay-debugging`, `launcher`, `smartautoclicker`): `BUILD SUCCESSFUL` (`4m 32s`)
  - `testFDroidDebugUnitTest`: skipped (no Kotlin source changed)
  - `lintFDroidDebug` (`6` resource modules): `BUILD SUCCESSFUL` (`3m 21s`), `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation` (`adb-auth` `0/5`, `launcher` `0/3`, `quality`/`backup`/`overlay-config-smart`/`overlay-debugging` `0/0`)
- **Next Step:**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` (`cpp_unlocked=true`) for signed `arm64-v8a` release APK + `static_gate.py --mode strict --cpp-unlocked --apk`.

---

## 12. ShizukuProvider & Settings UI Polish (2026-12-29)

- **Fixes (from Phase 3 on-device video test):**
  - `core/common/adb-auth/src/main/AndroidManifest.xml`: Added `rikka.shizuku.ShizukuProvider` (`${applicationId}.shizuku`, `exported="true"`, `multiprocess="false"`, `permission="android.permission.INTERACT_ACROSS_USERS_FULL"`) because `dev.rikka.shizuku:provider:13.1.5` does not auto-declare it, which left `Shizuku.pingBinder()` returning `false`.
  - `feature/launcher/src/main/res/values/strings.xml` & `values-ar/strings.xml`: Shortened `list_header_settings_auto_accessibility` to `Auto-Accessibility` / `التفعيل التلقائي` to prevent ellipsis truncation on portrait screens.
  - `core/common/designsystem/.../LoadableButton.kt`: Added `textAlign = TextAlign.Center` so 2-line wrapped button labels center cleanly.
  - `feature/launcher/.../SettingsScreen.kt`: Added `verticalAlignment = Alignment.CenterVertically` to the three 2-button rows in `WirelessAdbCard`, plus `horizontalScroll(rememberScrollState())`, `maxLines = 1`, `softWrap = false` on ADB command text so `WRITE_SECURE_SETTINGS` never wraps mid-word.
  - `core/common/adb-auth/src/main/AndroidManifest.xml`: Added `<queries>` entry for `moe.shizuku.privileged.api` for Android 11+ package visibility across non-HyperOS ROMs.
  - `feature/launcher/src/main/res/values/strings.xml` & `values-ar/strings.xml`: Shortened `button_wireless_start`, `button_wireless_open_settings`, and `button_wireless_grant_paired` so 2-button rows fit cleanly on one line.

---

## 13. Phase 5 Settings Polish, Auto-Reconnect, In-App Language & ADB Actions (S5.1–S5.4, 2026-12-29)

- **Branch:** `mod-5.0.0-beta01` (base `436a2a5`, `26 files changed, 2174 insertions(+), 171 deletions(-)`)
- **Atomic Commits:**
  - `7d93fe3` `fix(accessibility): cycle killed service and add silent Shizuku fallback` (`17` files)
  - `1bce918` `feat(i18n): add in-app language picker and localize settings feedback` (`10` files)
  - `d65e51c` `feat(settings): turn ADB grant commands into action buttons` (`11` files)
  - `6f3ff0a` `polish(settings): wrap Mini-HUD field in card and auto-collapse Wireless card` (`3` files)
- **Summary of S5.1–S5.4:**
  - **S5.1:** Added `AutoAccessibilityEnableResult.Restarted`, pure `removeAccessibilityService(...)`, and `Mutex`-serialized suspending `ensureEnabled(forceCycle, cycleDelayMs = 500L, cooldownMs = 10_000L)` with `NonCancellable` restore (cooldown gates only the remove/re-append cycle so `ACCESSIBILITY_ENABLED = 0` is still flipped to `1`). Added DataStore toggle `isAutoGrantWirelessBackupEnabled` (default `false`). Updated `ScenarioViewModel` with silent Shizuku fallback when `READY && hasPermission()` (60s cooldown, never prompts on `PERMISSION_REQUIRED`) and opt-in Wireless backup fallback when Shizuku is not `READY` and `Idle` (independent 60s cooldown). Updated `QSTileLauncherViewModel` and `SettingsViewModel` to force-cycle when stopped and poll up to `1_500L` ms in `150L` ms steps (`cooldownMs = 0L` on manual taps; never emits contradictory "already enabled" while stopped).
  - **S5.2:** Added `libs.androidx.appCompat` to `feature/launcher/build.gradle.kts`, `androidResources { generateLocaleConfig = true }` to `smartautoclicker/build.gradle.kts`, `smartautoclicker/src/main/res/resources.properties` (`unqualifiedResLocale=en`), and `AppLocalesMetadataHolderService` (`enabled="false"`, `exported="false"`, `autoStoreLocales="true"`) to `smartautoclicker/src/main/AndroidManifest.xml`. Converted `AutoAccessibilityFeedback` to `@StringRes` + `FeedbackArg` (zero `context.getString` or hardcoded English feedback strings left in `SettingsViewModel`; `HYPEROS_SECURITY_GUIDANCE` preserved). Added `LanguageSelectorField` (`SelectorField` + `ChoiceDialog` + `RadioButtonField`) under `Interface` with `System default` (`getEmptyLocaleList()`), `العربية`, and `English`.
  - **S5.3:** Added allowlisted `enum class GrantCommandType` (`WRITE_SECURE_SETTINGS`, `ACCESS_RESTRICTED_SETTINGS`, `RUN_ANY_IN_BACKGROUND`), `ShizukuPrivilegeGranter.grantSinglePrivilege(type)`, and `ShizukuShellUserService.buildGrantCommand(packageName, type)` (reusing `SAFE_PACKAGE_NAME_REGEX`; no arbitrary shell runner). Converted `AdbCommandsCard` to 3 compact action buttons with honest status badges (live `Boolean` for `WRITE_SECURE_SETTINGS`; neutral until session-verified `Success` for `appops`), keeping raw single-line horizontally scrollable commands and `Copy all commands` inside a collapsed-by-default expandable row (preserving `436a2a5`).
  - **S5.4:** Wrapped the `Mini-HUD pinned counter` `TextInputField` in an outlined `ContentCard` (`Mini-HUD` / `اللوحة المصغرة`). Made `WirelessAdbCard` collapsible, defaulting collapsed when `shizukuStatus == READY || hasWriteSecureSettingsPermission`, respecting manual override while `Idle`, and auto-expanding whenever `wirelessState !is WirelessPairingState.Idle`.
- **Forbidden Paths & R8 Check:**
  - Zero changes in `core/smart/detection/**`, `gradle/libs.versions.toml`, `build-logic/`, `core/smart/database/**`, `core/common/backup/**`, `core/common/intents/**`, `smartautoclicker/proguard-rules.pro`, or `.github/workflows/`.
  - `0` `::` callable references passed to `data class` constructors.
- **Verification Gates (`436a2a5..HEAD`, Mode A — no keystore/Drive, no `assembleFDroidRelease`, `-PabiFilters=arm64-v8a`):**
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: exit `0`, `RESULT: PASS` (`agents-budget` `42/150` lines / `6747/24576` bytes, `cpp-lock` explicitly unlocked, `schema-lock` `DATABASE_VERSION=29`, `app-id-lock` `"com.buzbuz.smartautoclicker"`, `conscrypt-version` `2.10.0`, `secret-hygiene` `0`, `r8-callable-ref` `0`).
  - XML validation: exit `0`, `PASS` — `feature/launcher/src/main/res/values/strings.xml` (`212` strings, `0` dups, all `41` added EN keys `translatable="false"`), `values-ar/strings.xml` (`xmlns:tools`, `212` strings, `0` dups, all `41` matching AR keys `tools:ignore="ExtraTranslation"`, matching placeholders), `smartautoclicker/src/main/AndroidManifest.xml` (valid, `AppLocalesMetadataHolderService` verified).
  - Code review: `PASS` (S5.1 `NonCancellable` restore / cooldown master-on / silent Shizuku / Wireless gating / polling; S5.2 locale config / `resources.properties` / `AppLocalesMetadataHolderService` / zero hardcoded English feedback; S5.3 allowlisted `GrantCommandType` / honest badges / collapsed raw commands; S5.4 `ContentCard` & `WirelessAdbCard` collapse logic; R8 clean).
  - Compile-first (`compileFDroidDebugKotlin` on `:core:common:permissions`, `:core:common:adb-auth`, `:core:common:settings`, `:feature:quick-settings-tile`, `:feature:launcher`, `:smartautoclicker`): exit `0`, `BUILD SUCCESSFUL in 1m` (`499 actionable tasks: 499 up-to-date`).
  - Unit tests (`testFDroidDebugUnitTest`): exit `0`, `BUILD SUCCESSFUL in 5m 14s` (`853 actionable tasks: 291 executed, 63 from cache, 499 up-to-date`), **39 suites / 521 tests / 0 failures / 0 errors / 0 skipped**:
    - `core/common/permissions`: `8` suites, `86` tests, `0` fail, `0` err, `0` skip
    - `core/common/adb-auth`: `6` suites, `50` tests, `0` fail, `0` err, `0` skip
    - `core/common/settings`: `2` suites, `45` tests, `0` fail, `0` err, `0` skip
    - `feature/quick-settings-tile`: `2` suites, `54` tests, `0` fail, `0` err, `0` skip
    - `feature/launcher`: `18` suites, `234` tests, `0` fail, `0` err, `0` skip
    - `smartautoclicker`: `3` suites, `52` tests, `0` fail, `0` err, `0` skip
  - Lint (`lintFDroidDebug`): exit `0`, `BUILD SUCCESSFUL in 4m 2s` (`858 actionable tasks: 435 executed, 23 from cache, 400 up-to-date`), `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation`:
    - `:core:common:adb-auth`: `0` errors, `5` warnings (`InlinedApi`: `2`, `TrustAllX509TrustManager`: `3`)
    - `:feature:launcher`: `0` errors, `3` warnings (`TrustAllX509TrustManager`: `3`)
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429` on the initial compile attempt (exit `1`); `@verifier` used a temporary scratch `/tmp/maven-mirror.init.gradle` redirecting Maven Central to `https://maven-central.storage-download.googleapis.com/maven2/` (keeping `gradlePluginPortal()` for `build-logic` `pluginManagement`). First mirrored compile hit the 10-min timeout at `:core:smart:database:kspFDroidDebugKotlin`, rerun succeeded (`exit 0`), and `/tmp/maven-mirror.init.gradle` was removed afterward.
- **Next Step (Mode A):**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` with `cpp_unlocked=true` to build the signed `arm64-v8a` release APK and run `static_gate.py --mode strict --cpp-unlocked --apk`.

---

## 14. S5 Audit Polish, Cold-Start Race & Post-Phase-4 Verification (`2026-12-29`)

- **Branch:** `mod-5.0.0-beta01` (base `f8b89e8`)
- **Fixes Applied (`fix(accessibility,settings): harden cold-start reconnect, cooldown, and S5 polish`):**
  1. **Cooldown placement & post-grant retry:** Moved `lastCycleTimestampMs = now` in `AutoAccessibilityEnabler.kt` to after `if (!wroteRemoved) return@withLock ...` so failed removal writes or `SecurityException` never consume the 10s cycle cooldown; passed `cooldownMs = 0L` on retries after silent Shizuku / Wireless ADB grants in `ScenarioViewModel.kt`; added regression tests in `AutoAccessibilityEnablerTest`.
  2. **Cold-start DataStore race:** Added `suspend fun awaitAutoAccessibilityEnabled(): Boolean` and `suspend fun awaitAutoGrantWirelessBackupEnabled(): Boolean` on `SettingsRepository`, implemented in `SettingsRepositoryImpl` via `dataSource.isAutoAccessibilityEnabled().first()` and `dataSource.isAutoGrantWirelessBackupEnabled().first()` (bypassing `SharingStarted.Eagerly` `StateFlow` `false` defaults). Confirmed no non-MockK `SettingsRepository` fakes exist in the repo. Updated `ScenarioViewModel.autoReconnectAccessibilityIfNeeded()` (launching coroutine first, checking `awaitAutoAccessibilityEnabled()`, re-checking `serviceConnection.isServiceStarted()` after suspend, and using `awaitAutoGrantWirelessBackupEnabled()`) and `QSTileLauncherViewModel.startPermissionFlow()`. Added cold-start tests in `SettingsRepositoryImplTests` and `ScenarioViewModelTest`.
  3. **Minor S5 polish:**
     - `QSTileLauncherViewModel.kt`: guarded `if (activity.isFinishing || activity.isDestroyed) return@launch` before `requestServicePermissions(...)`; stubbed `isFinishing`/`isDestroyed` in `QSTileLauncherViewModelTest` and added finishing/destroyed regression tests.
     - `SettingsUiState.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`: added `isReconnecting: Boolean = false` toggled in `try/finally` inside `reconnectAccessibilityNow()`, wired to `loading = state.isReconnecting` on the `Reconnect Now` `OutlinedLoadableButton`, with `CompletableDeferred` assertions in `SettingsViewModelTest`.
     - `SettingsViewModel.kt`: gated single `WRITE_SECURE_SETTINGS` Shizuku grant auto-reconnect on `settingsRepository.isAutoAccessibilityEnabled()` (matching `handlePrivilegeGrantResult`), updating `SettingsViewModelTest` for both `false` and `true`.
     - `SettingsScreen.kt`: updated `LanguageSelectorField` so tapping `System default` still calls `AppCompatDelegate.setApplicationLocales(LocaleListCompat.getEmptyLocaleList())` when `!appLocales.isEmpty` (e.g. a 3rd locale chosen in Android settings).
     - `feature/launcher/src/main/res/values-ar/strings.xml`: changed `title_mini_hud_settings` from `اللوحة المصغرة` to `Mini-HUD` (preserving `tools:ignore="ExtraTranslation"`).
- **Extra Focused Audit (`bc98a4e..HEAD` + `SmartAutoClickerService`, `ShizukuPrivilegeGranterImpl`, `WirelessAdbPrivilegeGranterImpl`, `SettingsScreen`, `SettingsViewModel`):**
  - **Proven Critical/High/Medium defects:** None remaining (`0` additional code commits needed).
  - **Verified clean:** `0` `::` callable references in `data class` constructors; `ShizukuProvider` + `<queries>` intact in `core/common/adb-auth/src/main/AndroidManifest.xml`; `AppLocalesMetadataHolderService` (`enabled="false"`, `exported="false"`, `autoStoreLocales="true"`) intact with `ScenarioActivity : AppCompatActivity()`; zero hardcoded user-visible English strings left in `SettingsScreen.kt` / `SettingsViewModel.kt` (excluding `SettingsPreview` and `"0"` in `formatCounterValue`); `grantViaShizuku` and `onAdbGrantCommandClicked` double-tap guards and `try/finally` intact; `ConditionsVerifier` OCR cache handles wall-clock rollback cleanly.
  - **Minor observations (deferred — no scope creep):**
    - `AdbCommandsCard` raw command text (`SettingsScreen.kt:1307-1314`): inside the collapsed-by-default raw command expander, `Modifier.horizontalScroll(rememberScrollState())` inherits `LayoutDirection.Rtl` in Arabic, anchoring offset `0` at the right edge (`...WRITE_SECURE_SETTINGS`) until scrolled left; wrapping in `LocalLayoutDirection provides LayoutDirection.Ltr` is a small future UI polish (`:feature:launcher` currently has no Compose UI test harness).
    - `AdbCommandsCard` action button labels (`SettingsScreen.kt:1244-1256`): `"منح WRITE_SECURE_SETTINGS"` beside `"اضغط للمنح"` / `"غير ممنوح"` may ellipsize cleanly on narrow ~360dp portrait displays (`maxLines = 1, overflow = TextOverflow.Ellipsis`).
    - `LanguageSelectorField` (`SettingsScreen.kt:1408`): `language?.lowercase()` uses the default locale instead of `Locale.ROOT` (benign for `"ar"`/`"en"`).
    - `SettingsViewModel.pairAndGrantWireless()` / `grantWirelessAlreadyPaired()`: no ViewModel-level job guard, though serialized by `WirelessAdbPrivilegeGranterImpl.operationMutex` and disabled in UI while busy.
    - `SettingsViewModel.handlePrivilegeGrantResult()` / `onAdbGrantCommandClicked()` read sync `isAutoAccessibilityEnabled()` (already loaded once `SettingsScreen` is rendered and tapped).
    - `HYPEROS_SECURITY_GUIDANCE` and `adb-auth` internal English status/error messages remain English (intentionally untouched to preserve existing `adb-auth`/`permissions` unit test assertions).
    - Pre-existing Phase 4 informational C++ notes in §11 remain untouched (`core/smart/detection/**` not edited).
- **Verification Gates (`f8b89e8..HEAD`, Mode A — no keystore/Drive, no `assembleFDroidRelease`, `-PabiFilters=arm64-v8a`):**
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: exit `0`, `RESULT: PASS`.
  - XML validation (`feature/launcher` EN/AR `strings.xml` + `adb-auth` & `smartautoclicker` manifests): exit `0`, `PASS` (`212` EN / `212` AR, `0` duplicates, `0` placeholder mismatches, `AR title_mini_hud_settings='Mini-HUD'` with `tools:ignore="ExtraTranslation"`, `EN` with `translatable="false"`).
  - `:smartautoclicker:generateFDroidDebugLocaleConfig`: exit `0`, `BUILD SUCCESSFUL in 36s` (no C++ build triggered); verified `smartautoclicker/build/generated/res/localeConfig/fDroid/debug/xml/_generated_res_locale_config.xml` (`android:defaultLocale="en"`, `en`, `ar`, + 10 locales) and `xml-v35/_generated_res_locale_config.xml` (`12` locales).
  - Compile-first (`compileFDroidDebugKotlin` on `:core:common:permissions`, `:core:common:settings`, `:feature:quick-settings-tile`, `:feature:launcher`, `:smartautoclicker`): exit `0`, `BUILD SUCCESSFUL in 5m 33s`.
  - Unit tests (`testFDroidDebugUnitTest`): exit `0`, `BUILD SUCCESSFUL in 3m 49s`, **`33` suites / `476` tests / `0` failures / `0` errors / `0` skipped**:
    - `core/common/permissions`: `8` suites, `87` tests, `0` fail, `0` err, `0` skip
    - `core/common/settings`: `2` suites, `47` tests, `0` fail, `0` err, `0` skip
    - `feature/quick-settings-tile`: `2` suites, `55` tests, `0` fail, `0` err, `0` skip
    - `feature/launcher`: `18` suites, `234` tests, `0` fail, `0` err, `0` skip
    - `smartautoclicker`: `3` suites, `53` tests, `0` fail, `0` err, `0` skip
  - Lint (`:feature:launcher:lintFDroidDebug`): exit `0`, `BUILD SUCCESSFUL in 3m 51s`, `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation`, `3` pre-existing `TrustAllX509TrustManager` warnings.
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429` (including via `plugins.gradle.org` for `build-logic:convention`); used scratch `/tmp/maven-mirror.init.gradle` prepending `https://maven-central.storage-download.googleapis.com/maven2/` before `gradlePluginPortal()` (preserving the implicit portal in `build-logic`) and rewriting `MavenRepo` URLs, then deleted the scratch init script before pushing.
- **Next Step (Mode A):**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` with `cpp_unlocked=true` to build the signed `arm64-v8a` release APK and run `static_gate.py --mode strict --cpp-unlocked --apk`.

---

## 15. Language Dialog Crash Fix, ADB/RTL Polish & Safety Sweep (`2026-12-29`)

- **Branch:** `mod-5.0.0-beta01` (base `f245ef3`)
- **Commit:** `2e90618` `fix(settings): fix Language dialog crash and polish ADB/RTL/reconnect UX` (`8 files changed, 249 insertions(+), 176 deletions(-)`)
- **Fixes Applied:**
  1. **`Language` picker crash (`Critical`):** Replaced unwrapped `ChoiceDialog(...)` (which hosts `Column(Modifier.verticalScroll(...))`) inside `Settings`'s vertically scrolling `Box` in `SettingsScreen.kt` (`LanguageSelectorField`) with Material 3 `AlertDialog(...)` (`Column(Modifier.selectableGroup())`, 3 `RadioButtonField` entries, `confirmButton` Cancel `TextButton`), matching `DeleteScenarioDialog` / `ScenarioTagsDialog`. Removed unused `ChoiceDialog`, `Spacer`, and `width` imports. Changed `language?.lowercase()` to `language?.lowercase(Locale.ROOT)` while preserving the `shouldApply` guard for clearing a 3rd locale on `System default`.
  2. **`ShizukuGrantCard` busy vs. loading (`Minor`):** Split `isGranting` (`state.isShizukuGranting`, wired to `loading`) from `isBusy` (`state.isShizukuGranting || state.grantingCommandType != null`, wired to `enabled = !isBusy` on `Grant via Shizuku`, `Open Shizuku`, and `Refresh`).
  3. **Visible Settings/ADB feedback (`Medium`):** Added `SnackbarHostState` + `SnackbarHost` on `Settings` `Scaffold`, `AutoAccessibilityFeedback.resolveMessage(context)` (`Context.getString`), and `LaunchedEffect(latestFeedback)` (dismissing active snackbar before showing `SnackbarDuration.Short` with dismiss action). Added monotonic `id: Long = 0L` on `AutoAccessibilityFeedback` with `AtomicLong` `setFeedback(...)` in `SettingsViewModel` (so repeated identical taps re-trigger the snackbar) plus `rememberSaveable` `lastShownFeedbackId` so locale-switch/rotation does not replay a stale snackbar. Kept `FeedbackBannerCard` in place.
  4. **Stale ADB card copy (`Minor`):** Updated `desc_adb_ashell_commands` in `feature/launcher/src/main/res/values/strings.xml` (preserving `translatable="false"`) and `values-ar/strings.xml` (preserving `tools:ignore="ExtraTranslation"`).
  5. **Arabic RTL & spacing polish (`Minor`):** Wrapped raw monospace command `Text` (`horizontalScroll`) in `AdbCommandsCard` with `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)` and removed the redundant `Spacer(Modifier.width(KlickrTheme.spacing.xs))` after `Text(Modifier.weight(1f))` in the action button `Row`.
  6. **Lifecycle & DataStore consistency (`Minor`):** Switched `SettingsViewModel.handlePrivilegeGrantResult()` and `onAdbGrantCommandClicked()` to `settingsRepository.awaitAutoAccessibilityEnabled()` (stubbed in `SettingsViewModelTest`). Added `!serviceConnection.isServiceStarted()` re-checks before both post-grant `ensureEnabled(forceCycle = true, cooldownMs = 0L)` retries in `ScenarioViewModel` with two regression tests in `ScenarioViewModelTest`.
- **Dialog / `verticalScroll` / Diff Safety Sweep (`ea4d2be..HEAD`):**
  - **Proven additional `Critical` / `High` / `Medium` bugs:** None (`0` extra code commits needed).
  - **Verified dialog window hosts (`ChoiceDialog` / `DialogScaffold` / `AlertDialogContent`):**
    - `feature/launcher/.../ConditionsMigrationDialog.kt` (`AlertDialogContent`) -> `ScenarioNavHost.kt` `dialog<ConditionsMigrationRoute>`
    - `feature/launcher/.../ScenarioNameDialog.kt` (`AlertDialogContent`) -> `ScenarioCopyScreen` / `ScenarioRenameScreen` -> `ScenarioNavHost.kt` `dialog<ScenarioCopyRoute>` / `dialog<ScenarioRenameRoute>`
    - `feature/launcher/.../ScenarioCreationDialog.kt` (`DialogScaffold`) -> `ScenarioNavHost.kt` `dialog<ScenarioCreationRoute>` in `SheetDialogContainer`
    - `feature/launcher/.../ScenarioPickerDialog.kt` (`DialogScaffold`) -> `LauncherOverlayEntries.kt` `entry<ScenarioPickerDestination>` (overlay window host)
    - `feature/backup/.../RenameScenarioDialog.kt` (`AlertDialogContent`) -> wrapped in `androidx.compose.ui.window.Dialog`
    - `feature/quick-settings-tile/.../ScenarioTileScreen.kt` (`DialogScaffold`) -> `ScenarioTileScreenEntries.kt` `dialog<ScenarioTileRoute>` in `SheetDialogContainer`
    - `feature/overlay-config-smart/.../ActionTypeSelectionDialog.kt` & `feature/overlay-config-dumb/.../DumbActionTypeSelectionDialog.kt` (`ChoiceDialog`) -> overlay entry hosts (`SmartConfigOverlayEntries.kt`, `DumbConfigOverlayEntries.kt`)
  - **Nested scroll & diff scan:** `0` files with multiple `verticalScroll`/`LazyColumn`/`LazyVertical*` containers in `feature/launcher`, `feature/backup`, or `feature/quick-settings-tile`; `0` unwrapped `ChoiceDialog` remaining; `0` missing `remember` on added state; `0` `::` callable references in `data class` constructors; forbidden paths untouched; `ShizukuProvider` and `<queries>` intact in `core/common/adb-auth/src/main/AndroidManifest.xml`.
  - **Minor notes (no change):** `SettingsViewModel.pairAndGrantWireless()` / `grantWirelessAlreadyPaired()` remain serialized by `WirelessAdbPrivilegeGranterImpl.operationMutex` and disabled in UI while busy; `HYPEROS_SECURITY_GUIDANCE` and `adb-auth` internal English messages remain unchanged to preserve existing unit tests.
- **Verification Gates (Mode A — no keystore/Drive, no `assembleFDroidRelease`, `-PabiFilters=arm64-v8a`):**
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: exit `0`, `RESULT: PASS`.
  - XML validation (`feature/launcher/src/main/res/{values,values-ar}/strings.xml`): exit `0`, `XML VALIDATION: PASS` (`223` EN / `223` AR, `0` dups, `0` placeholder mismatches, `0` missing `ExtraTranslation`, `translatable="false"` / `tools:ignore="ExtraTranslation"` intact on `desc_adb_ashell_commands`).
  - Compile-first (`:feature:launcher:compileFDroidDebugKotlin :smartautoclicker:compileFDroidDebugKotlin`): exit `0`, `BUILD SUCCESSFUL in 8m 32s` (`0` warnings in modified modules).
  - Unit tests (`:feature:launcher:testFDroidDebugUnitTest :smartautoclicker:testFDroidDebugUnitTest`): exit `0`, `BUILD SUCCESSFUL in 3m 44s`, **`21` suites / `289` tests / `0` failures / `0` errors / `0` skipped**:
    - `feature/launcher`: `18` suites, `234` tests, `0` fail, `0` err, `0` skip
    - `smartautoclicker`: `3` suites, `55` tests, `0` fail, `0` err, `0` skip
  - Lint (`:feature:launcher:lintFDroidDebug`): exit `0`, `BUILD SUCCESSFUL in 5m 4s`, `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation`, `3` pre-existing `TrustAllX509TrustManager` warnings.
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429` (including via `plugins.gradle.org` for `build-logic:convention`); used scratch `/tmp/maven-mirror.init.gradle` prepending `https://maven-central.storage-download.googleapis.com/maven2/` before `gradlePluginPortal()` (preserving implicit portal in `build-logic`) and rewriting `MavenRepo` URLs, then deleted `/tmp/maven-mirror.init.gradle` before pushing.
- **Next Step (Mode A):**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` with `cpp_unlocked=true` to build the signed `arm64-v8a` release APK and verify `static_gate.py --mode strict --cpp-unlocked --apk`.

---

## 16. Phase 6 Power Automation, AI-Ready JSON & Multi-User Sync (`S6.1–S6.5`, `2026-12-29`)

- **Branch:** `mod-5.0.0-beta01` (base `c45e4e7`, `45 files changed, 6231 insertions(+), 226 deletions(-)`)
- **Commits:**
  - `95b4c93` `feat(adb-auth): add PROJECT_MEDIA grant and allowlisted multi-user Shizuku manager` (`11` files)
  - `268f51a` `feat(settings,backup): add settings.json codec, AI schema copy, and direct JSON scenario import` (`22` files)
  - `dca1afb` `feat(service): add volume-down quick toggle and declare canTakeScreenshot` (`3` files)
  - `471bb62` `feat(launcher): polish settings, add presets, volume toggle, recoveryGroupId, counters, and multi-user sync` (`9` files — combines `S6.4` and `S6.5` as one verified commit because both slices share `SettingsUiState.kt`, `SettingsViewModel.kt`, `SettingsScreen.kt`, `strings.xml`, and `SettingsViewModelTest.kt`, avoiding an untested intermediate state)
- **Summary of S6.1–S6.5:**
  - **S6.1 (`core/common/adb-auth`):** Added `GrantCommandType.PROJECT_MEDIA` (`appops set <pkg> PROJECT_MEDIA allow`) to `ShizukuShellUserService` and `AdbGrantCommands`, running `PROJECT_MEDIA` as best-effort/non-fatal in batch `ShizukuPrivilegeGranterImpl.grantPrivileges()` while keeping `grantSinglePrivilege(GrantCommandType.PROJECT_MEDIA)` exact. Enforced a strict server-side `parseAllowlistedCommand()` validator inside `ShizukuShellUserService` and replaced `ProcessBuilder("sh", "-c", ...)` with tokenized `ProcessBuilder(argv)` (rejecting non-allowlisted commands, shell metacharacters, traversal, and invalid user IDs). Added `ShizukuMultiUserManager` (`listSecondaryUsers`, `installAndGrantForUser`, `copySyncFileToUser`), bound in `ShizukuAuthModule`, with `.trim()` user-name parsing (`"security space"`, `" Island "`), stopped-user guards, and `/storage/emulated/<userId>/Download/KlickrSync/<fileName>` sync path. `ShizukuProvider` and `<queries>` in `AndroidManifest.xml` untouched.
  - **S6.2 (`core/common/settings`, `feature/backup`):** Added `isVolumeKeyToggleEnabled` (default `false`), `HumanizerPreset` (`SUBTLE`, `BALANCED`, `AGGRESSIVE`, `CUSTOM`), `SettingsSnapshot`, and reflection-free `SettingsSnapshotCodec` (`formatVersion = 1`, `libs.kotlinx.serialization.json` without compiler plugin, ignores unknown keys, clamps numeric fields and rejects `NaN`/non-finite/malformed/unsupported versions). Added `RawJsonScenarioZipper` (`dumb-1/1.json` vs `1/1.json`, stale cleanup >1h, exit cleanup via `BackupScreenEntries`), `AiScenarioPromptBuilder` (real `DisplayConfigManager` resolution, v3 Simple & v29 Smart valid JSON examples), and **Settings & AI JSON** card in `BackupHomeScreen` (`Export klickr_settings.json`, `Import settings.json`, `Copy AI Scenario Prompt`, `Import Raw Scenario .json`). Existing `.zip` backup/import flow and `DATABASE_VERSION = 29` untouched.
  - **S6.3 (`smartautoclicker`):** Added `android:canTakeScreenshot="true"` in `accessibilityservice.xml`, implemented `consumedVolumeDown` quick play/pause toggle in `LocalService.onKeyEvent` (ignores repeats, swallows matching `ACTION_UP`, resets in `cleanUpScenario()`), and added `LocalServiceVolumeToggleTest` (`mockkConstructor(ServiceNotificationController::class)` since `androidApp` lacks Robolectric resources).
  - **S6.4 & S6.5 (`feature/launcher`):** Fixed `FeedbackTone.SUCCESS` contrast (`success.copy(alpha = 0.14f)` + `onSurface` + subtle border) and LTR BiDi wrapping on `appVersion`; added `PROJECT_MEDIA` 4th button in `AdbCommandsCard` with honest session-verification (Shizuku batch marks 3 core grants, single `PROJECT_MEDIA` and Wireless ADB mark `PROJECT_MEDIA`); added Volume-Down `SwitchField`, `AnimatedVisibility` collapse on all 5 Engine cards, `HumanizerPreset` `FlowRow` `FilterChip`s, `recoveryGroupId` `EngineLongField` (`0L <-> -1L` sentinel), and Material 3 `AlertDialog` `PersistentCountersDialog` outside `verticalScroll`. Added collapsible `MultiUserSyncCard` (`SyncFileWriter` using `MediaStore.Downloads` `Download/KlickrSync/` with `IS_PENDING` lifecycle, suspending `finalize()`/`discard()` on `ioDispatcher`, API < 29 fallback) with per-user `Install & Grant` / `Sync Settings` / `Sync Scenarios` and always-visible `Import klickr_settings.json` button + helper.
- **Verification Rounds & Fixes Applied:**
  - Round 1 caught: `@param:` on secondary constructor (`ShizukuMultiUserManagerImpl.kt`), missing server-side allowlist in `ShizukuShellUserService.kt` (removed `sh -c`), inline `{...}` prose in `AiScenarioPromptBuilder.kt:53`, `LocalContextGetResourceValueCall` in `BackupScreenEntries.kt:152`, and non-suspending `SyncDestination.finalize/discard` (fixed to `suspend` on `ioDispatcher`).
  - Round 2 caught: `TYPE_INTERSECTION_AS_REIFIED_ERROR` in `SettingsScreen.kt:1074, 1108` (fixed via `map<FeedbackArg, Any> { ... }.toTypedArray()`).
  - Round 3–4 caught: missing Robolectric resources in `LocalServiceVolumeToggleTest.kt` (fixed via `mockkConstructor(ServiceNotificationController::class)` and removal of stray `import io.mockk.anyConstructed`).
- **Verification Gates (Mode A — no keystore/Drive, no `assembleFDroidRelease`, `-PabiFilters=arm64-v8a`):**
  - Forbidden path & manifest lock check: `exit 0` (`PASS` — zero edits to `core/smart/detection/**`, `build-logic/`, `gradle/libs.versions.toml`, `core/smart/database/**`, `core/common/backup/**`, `core/common/intents/**`, `smartautoclicker/proguard-rules.pro`, `.github/workflows/`, or `libs.kotlin.reflect`; zero raster assets; zero `ChoiceDialog`/`DialogScaffold`/`AlertDialogContent` inside `verticalScroll`).
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: `exit 0`, `RESULT: PASS` (`agents-budget` `44/150` lines / `7406/24576` bytes, `cpp-lock` explicitly unlocked, `schema-lock` `DATABASE_VERSION=29`, `app-id-lock` `"com.buzbuz.smartautoclicker"`, `conscrypt-version` `2.10.0`, `secret-hygiene` `0`, `r8-callable-ref` `0`).
  - XML validation (`feature/backup` 14 EN/AR pairs, `feature/launcher` 44 EN/AR pairs, `accessibilityservice.xml`): `exit 0`, `PASS` (`0` duplicates, `0` placeholder mismatches, all EN `translatable="false"`, all AR `tools:ignore="ExtraTranslation"`).
  - Compile-first (`compileFDroidDebugKotlin` on all 5 modules): `exit 0`, `PASS`.
  - Unit tests (`testFDroidDebugUnitTest`): `exit 0`, **`39` suites / `511` tests / `0` failures / `0` errors / `0` skipped**:
    - `core/common/adb-auth`: `7` suites, `70` tests, `0` fail, `0` err, `0` skip
    - `core/common/settings`: `4` suites, `60` tests, `0` fail, `0` err, `0` skip
    - `feature/backup`: `6` suites, `72` tests, `0` fail, `0` err, `0` skip
    - `feature/launcher`: `18` suites, `244` tests, `0` fail, `0` err, `0` skip
    - `smartautoclicker`: `4` suites, `65` tests, `0` fail, `0` err, `0` skip
  - Lint (`lintFDroidDebug`): `exit 0`, `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation`:
    - `core/common/adb-auth`: `0` errors, `5` pre-existing warnings (`InlinedApi`/`TrustAllX509TrustManager`)
    - `feature/backup`: `0` errors, `0` warnings
    - `feature/launcher`: `0` errors, `5` warnings (`2` `PluralsCandidate` + `3` transitive `TrustAllX509TrustManager`)
- **Environment Note:**
  - `repo.maven.apache.org` returned HTTP `429`; `@verifier` used a temporary `/tmp/maven-mirror.init.gradle` redirecting Maven Central to Google's mirror (`https://maven-central.storage-download.googleapis.com/maven2/`), confirmed deleted afterward.
- **Next Step (Mode A):**
  - Trigger GitHub Actions `.github/workflows/build-mod-release.yml` with `cpp_unlocked=true` to build the signed `arm64-v8a` release APK and verify `static_gate.py --mode strict --cpp-unlocked --apk`, before starting Phase 7 (`:core:common:ai-agent`).

---

## 17. Phase 7 AI Agent, Offline UI-Tree & Loopback Bridge (`S7.1–S7.4`, `2026-12-29`)

- **Branch:** `mod-5.0.0-beta01` (base `8205ceb`, `51 files changed, 11197 insertions(+), 4 deletions(-)`)
- **Atomic Commits:**
  - `374c015` `feat(ai-agent): add capture, UI-tree, Set-of-Mark, keystore vault, and offline routine engine` (`20` files)
  - `e46304f` `feat(ai-agent): add BYOK HTTP client, snapshot-to-scenario, and live agent loop` (`7` files)
  - `0df8c63` `feat(ai-agent,service): add loopback bridge, ADB control receiver, and service binding` (`16` files)
  - `44dbae6` `feat(launcher): add AI Agent & Local Bridge settings card` (`8` files)
- **Summary of S7.1–S7.4:**
  - **S7.1 (`:core:common:ai-agent` core):** Registered `:core:common:ai-agent` (`buzbuz.androidLibrary`, `buzbuz.androidUnitTest`, `buzbuz.flavour`, `buzbuz.hilt`; zero heavy external dependencies, zero `@Serializable` compiler plugin). Added locked `domain/` contracts, `DataStoreAgentConfigStore` (`ai_agent_settings`, clamped `1..50` / `1024..65535`, zero secrets), `KeystoreAgentSecretVault` (`ai_agent_secrets_v1` private `SharedPreferences` + AndroidKeyStore `AES/GCM/NoPadding`, random 12-byte IV, fail-closed without plaintext fallback, 32-byte hex `SecureRandom` Bearer token, masked preview), `AndroidSilentScreenshotCapture` (API 30+ `takeScreenshot()`, `Mutex`-serialized `>= 1_000L` ms floor + `3_000L` ms cache, single `1_050L` ms backoff retry on `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT`, unconditional `HardwareBuffer.close()` in `finally`), `AndroidUiTreeSnapshotter` (skips `ownPackageName`, prunes invisible/zero-area/offscreen/empty containers, caps at `100` nodes, 16-hex SHA-256 structural hash, safe empty list for Unity/Unreal games), `AndroidSetOfMarkRenderer` (`maxSide <= 1080` no upscale, `[N]` high-contrast badges, JPEG + Base64 `NO_WRAP`), `DefaultRoutineJsonCodec` (reflection-free codec for all 12 step types), and `DefaultOfflineUiRoutineEngine` (all 12 steps with cooperative cancellation).
  - **S7.2 (`:core:common:ai-agent` API & agent):** Added `HttpUrlConnectionAiProviderClient` (`HttpURLConnection`/`HttpsURLConnection`, `15s`/`25s` timeouts, `2 MB` read cap, `instanceFollowRedirects = false`, `https://` required outside strict `127.0.0.1`/`localhost`, `GEMINI` `x-goog-api-key` header only, `OPENAI_COMPATIBLE` Bearer with `/v1` dedup, `LOCAL_TERMUX` loopback `/v1/chat/completions`, secret scrubbing on all errors), `DefaultAgentServiceBridge`, `DefaultSnapshotToScenarioUseCase` (`$0` clipboard prompt + SoM snapshot + `OFFLINE_ROUTINE` / `KLICKR_SIMPLE` / `KLICKR_SMART` validation), and `DefaultLiveAiAgentController` (`maxSteps` `1..50`, strict action allowlist, 3-repeat duplicate-action loop breaker on unchanged `structuralHash`, cooperative child-`async` `stop()`).
  - **S7.3 (`bridge`, `di`, `smartautoclicker`):** Added `LoopbackBridgeServer` (`127.0.0.1`-only `ServerSocket`, OFF by default, constant-time `MessageDigest.isEqual` Bearer auth, `16 KB` header / `1 MB` body / `5s` timeout, 8 allowlisted JSON routes, zero shell execution) and `AiAgentModule` (12 `@Binds @Singleton` bindings). Wired `SmartAutoClickerService` (`ServiceAgentDeviceController`, optional auto-start strictly when `bridgeEnabled == true`, full stop/clear/detach in `onUnbind()`, non-secret `dump()`), `LocalService` (`playFromBridge`/`pauseFromBridge`/`getBridgeStatusJson`), `network_security_config.xml` (cleartext allowed strictly for `127.0.0.1`/`localhost`), `INTERNET`, `DUMP`-protected exported `AdbControlReceiver` (`ACTION_AGENT_CONTROL`, 8 allowlisted commands, ProGuard `-keep`), `AgentOverlayManager` (`TYPE_ACCESSIBILITY_OVERLAY` with `TYPE_APPLICATION_OVERLAY` fallback, pure programmatic Views, draggable RTL-aware pill + red STOP + focus-aware expanded panel), `AiAgentAppModule`, and 19 EN/AR string pairs.
  - **S7.4 (`feature/launcher`):** Added collapsible `AiAgentSettingsCard` (collapsed by default) in `SettingsScreen` below `EngineReliabilitySection`, `OfflineUiRoutinesDialog` (Material 3 `AlertDialog` outside `verticalScroll`), `AiAgentUiState`, `SettingsViewModel` wiring (config serialization via `lastAiConfigUpdateJob`, in-memory-only API key draft, `EXTRA_IS_SENSITIVE` clipboard copy on API 33+, secret scrubbing, separate `lastShownAiFeedbackId` snackbar), 73 EN/AR string pairs (`translatable="false"` / `tools:ignore="ExtraTranslation"`), and 11 new unit tests in `SettingsViewModelTest`.
- **Verification Rounds & Fixes Applied:**
  - Wave 1 caught and fixed `LoopbackBridgeServer.kt:265` (`JsonObjectBuilder.put()` returns previous value, overwriting `bridgePort` with `JsonNull`), `DefaultLiveAiAgentController.kt:135-145` (child `async` cancellation so `stop()` returns `AgentRunState.Stopped` cleanly), and `@OptIn(ExperimentalCoroutinesApi::class)` in `DefaultLiveAiAgentControllerTest.kt`.
  - Wave 2 caught and fixed 1 Lint error in `SettingsScreen.kt:261` (`LocalContextGetResourceValueCall`, hoisted `stringResource(R.string.label_ai_agent_bridge_token)`).
- **Verification Gates (Mode A — no keystore/Drive, no `assembleFDroidRelease`, `-PabiFilters=arm64-v8a`):**
  - Forbidden path, lock, raster & dependency audit vs `8205ceb`: `exit 0`, `PASS` (`0` edits to `core/smart/detection/**`, `build-logic/`, `gradle/libs.versions.toml`, `core/smart/database/**`, `core/common/backup/**`, `core/common/intents/**`, `core/common/settings/**`, `.github/workflows/`; `ShizukuProvider` + `<queries>`, `android:canTakeScreenshot="true"`, `libs.kotlin.reflect`, and `AdbControlReceiver` `-keep` rule intact; `0` raster assets; `0` banned deps).
  - `python3 scripts/static_gate.py --mode strict --cpp-unlocked`: `exit 0`, `RESULT: PASS` (`agents-budget` `44/150` lines / `7406/24576` bytes, `cpp-lock` explicitly unlocked, `schema-lock` `DATABASE_VERSION=29`, `app-id-lock` `"com.buzbuz.smartautoclicker"`, `conscrypt-version` `2.10.0`, `secret-hygiene` `0`, `r8-callable-ref` `0`).
  - XML & EN/AR parity audit (7 XMLs): `exit 0`, `PASS` (`smartautoclicker` `19/19`, `feature/launcher` `73/73`, `0` duplicates, `0` placeholder mismatches, `0` missing `translatable="false"` or `tools:ignore="ExtraTranslation"`).
  - Safety scan: `0` `ChoiceDialog`/`DialogScaffold`/`AlertDialogContent` in S7 UI, `0` `::` in `data class`, only 2 `Log.w` calls (`KeystoreAgentSecretVault.kt`, exception class name only), `0` raw secrets in state/feedback/dumpsys.
  - Compile-first (`compileFDroidDebugKotlin` on `:core:common:ai-agent`, `:feature:launcher`, `:smartautoclicker`): `exit 0`, `PASS`.
  - Unit tests (`testFDroidDebugUnitTest`): `exit 0`, **`34` suites / `395` tests / `0` failures / `0` errors / `0` skipped**:
    - `:core:common:ai-agent`: `11` suites, `56` tests, `0` fail, `0` err, `0` skip
    - `:feature:launcher`: `18` suites, `255` tests, `0` fail, `0` err, `0` skip (`SettingsViewModelTest` `72/72`)
    - `:smartautoclicker`: `5` suites, `84` tests, `0` fail, `0` err, `0` skip (`AdbControlReceiverTest` `19/19`)
  - Lint (`lintFDroidDebug`): `exit 0`, `0` errors, `0` `MissingTranslation`, `0` `ExtraTranslation`:
    - `:core:common:ai-agent`: `0` errors, `6` `UseKtx` warnings
    - `:feature:launcher`: `0` errors, `6` warnings (`3` `PluralsCandidate` + `3` pre-existing transitive `TrustAllX509TrustManager`)
- **Deferred Minor Notes (non-blocking):**
  - `AiAgentSettingsCard.kt:396,398` has 2 Compose deprecation warnings (`VisualTransformation`/`PasswordVisualTransformation`); `strings.xml:324,332,373` has `3` `PluralsCandidate` warnings; `:core:common:ai-agent` has `6` `UseKtx` warnings.
- **Environment & CI Handoff (Mode A):**
  - `repo.maven.apache.org` returned HTTP `429`; `@verifier` used a temporary `/tmp/maven-mirror.init.gradle` redirecting Maven Central to Google's mirror (`https://maven-central.storage-download.googleapis.com/maven2/`), deleted afterward.
  - `gh auth status` exit `0` (`johndan10` authenticated via `GH_TOKEN`). CI was **not** triggered automatically; ready for manual `workflow_dispatch` on `.github/workflows/build-mod-release.yml` (`cpp_unlocked=true`) to build and verify the signed `arm64-v8a` R8 release APK with `static_gate.py --mode strict --cpp-unlocked --apk`.


