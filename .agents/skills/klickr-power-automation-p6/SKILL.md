---
name: klickr-power-automation-p6
description: Implement Phase 6 Kotlin-only power automation & multi-user sync (PROJECT_MEDIA, canTakeScreenshot, settings.json + direct JSON import + AI schema copy, Shizuku multi-user install/grant/sync, Volume-Down toggle, Humanizer presets, collapsible Engine cards, Persistent Counters/recoveryGroupId UI, contrast & BiDi polish).
---

# Klick'r Phase 6 — Power Automation, AI-Ready JSON & Multi-User Sync

## Trigger Scope
- **Use when:** Implementing Phase 6 (`S6.1–S6.5`) in Kotlin/XML/Manifest.
- **Do NOT use when:** Editing C++/CMake (`core/smart/detection/**`) or Room DB (`DATABASE_VERSION = 29`).

## Hard Locks
- **Zero C++ edits:** Never touch `core/smart/detection/**`, `build-logic/`, `gradle/libs.versions.toml` (unless explicitly approved), `core/smart/database/**`, `core/common/intents/**`, `smartautoclicker/proguard-rules.pro`, or `.github/workflows/`.
- Always run `python3 scripts/static_gate.py --mode strict --cpp-unlocked`.
- **I18N:** Every new EN string in `values/strings.xml` MUST have `translatable="false"`; matching AR string in `values-ar/strings.xml` MUST have `tools:ignore="ExtraTranslation"`.
- **R8:** Zero `::` callable references in `data class` constructors.
- **No raster UI assets:** Never add PNG/JPG icons from image generators; use Compose Vector Drawables or existing `core/common/designsystem` icons.
- **Activity dialogs:** Never place `ChoiceDialog`, `DialogScaffold`, or `AlertDialogContent` directly inside `verticalScroll` — use Material 3 `AlertDialog` or `AlertDialogWindow`.

## Mandatory Gotchas
1. **Verified `PROJECT_MEDIA` (Poco F6, Android 16 / HyperOS):**
   - `appops set com.buzbuz.smartautoclicker PROJECT_MEDIA allow` succeeds on target device.
   - Add `PROJECT_MEDIA` to `GrantCommandType` and `AdbGrantCommands` (strictly allowlisted, no arbitrary shell runner).
   - In batch `grantPrivileges()`, run `PROJECT_MEDIA` as **best-effort/non-fatal** so ROMs that block it still succeed on the 3 core permissions.
2. **Multi-User Parser (`pm list users`) & `UID 2000` Boundary:**
   - Real device output example:
     - `UserInfo{0:Owner:4c13} running`
     - `UserInfo{10:security space:413}`
     - `UserInfo{11: Island :10b0}`
   - Parse with `Regex("""UserInfo\\{(\\d+):([^:]*):([0-9a-fA-F]+)\\}(?:\\s+(running))?""")`, call `.trim()` on user names, exclude the current user ID, and validate `userId in 1..99999`.
   - Never allow arbitrary shell commands in `ShizukuShellUserService` — expose only strictly allowlisted actions (`listUsers`, `installAndGrantForUser`, `copySyncBundleToUser`).
   - **`UID 2000` cannot read `/data/user/0/<pkg>/...` in non-debuggable release builds.** Write the exported sync archive (`klickr_sync.zip` or `klickr_settings.json`) to a public Downloads folder (`Download/KlickrSync/`) via `MediaStore.Downloads` (API 29+, zero runtime storage permission for app-owned files; fallback to `getExternalFilesDir` on API < 29), then let Shizuku copy it to `/storage/emulated/<targetUserId>/Download/KlickrSync/` ONLY when `targetUser.isRunning == true` (FBE unlocked). Target user imports via standard SAF `OpenDocument`.
3. **`settings.json` Serialization (R8-Safe, No Reflection):**
   - Avoid plain `org.json` in non-Robolectric JVM tests — use `kotlinx.serialization.json` (`buildJsonObject` / `Json.parseToJsonElement`) without reflection (already available via `libs.kotlinx.serialization.json`).
   - Include a schema integer `"formatVersion": 1`. Ignore unknown keys and clamp/validate all numeric fields on import.
   - Do **NOT** break existing `.zip` scenario backup format or `DATABASE_VERSION = 29`.
4. **Volume-Down Quick Toggle (`LocalService.kt:302-319`):**
   - `SmartAutoClickerService` already calls `requestFilterKeyEvents(true)` on scenario start and forwards `onKeyEvent` to `LocalService.onKeyEvent`.
   - Gate on `isStarted && settingsRepository.isVolumeKeyToggleEnabled()` and `event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN`.
   - Handle `ACTION_DOWN` when `event.repeatCount == 0` to call `play()` or `pause()`, track `consumedVolumeDown = true`, and also return `true` on the matching `ACTION_UP` so Android does not change media volume. Reset `consumedVolumeDown = false` in `cleanUpScenario()`.
5. **`accessibilityservice.xml` Silent Screenshot Prep:**
   - Add `android:canTakeScreenshot="true"` to `smartautoclicker/src/main/res/xml/accessibilityservice.xml` (harmless on API < 30; required for Phase 7 silent capture).
6. **UI Polish (from `ea8804e` device video):**
   - `FeedbackBannerCard` (`SettingsScreen.kt`): replace low-contrast `primaryContainer` background on `FeedbackTone.SUCCESS` with a legible high-contrast surface tint (e.g. `KlickrTheme.colors.success.copy(alpha = 0.14f)` with `MaterialTheme.colorScheme.onSurface` text + subtle border).
   - `appVersion` (`SettingsScreen.kt`): wrap description text in `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)` so `5.0.0-beta01` never reverses in Arabic RTL.
   - `EngineReliabilitySection`: add `HumanizerPreset` chips (`Subtle`, `Balanced`, `Aggressive`, `Custom`) and keep feature cards compact when their switch is `OFF`.
