---
name: klickr-overlay-and-m3-ui
description: Redesign Klick'r Landscape floating overlay (Horizontal Pill, collapsible translucent Mini-HUD, touch-through LiveDebuggingPanel fixing #944, Quick Event Group Switcher, 30-event diagnostic log) and Launcher/Backup Material 3 UX.
---

# Klick'r Landscape Overlay & Material 3 UI (Phase 3 UI Track)

## Trigger Scope
- **Use when:** Implementing Phase 3 UI slices (`S3.4–S3.6`): Landscape floating bar, collapsible Mini-HUD, touch-through debug overlay (`#944`), Quick Group Switcher, Ring-Buffer log, and Launcher/Backup M3 improvements.
- **Do NOT use when:** Modifying `DetectorEngine`, `ImageReaderProxy`, `ActionExecutor`, `AndroidManifest` permissions, `Room DB`, or `C++`.

## Module Ownership
- **Allowed:** `core/common/designsystem`, `core/common/overlays` (menu/overlay UI & non-touchable HUD layer), `feature/overlay-config-smart/ui`, `feature/overlay-debugging/ui`, `feature/launcher/ui`, `feature/backup/ui`, `core/common/settings` (UI preference keys in DataStore).
- **Forbidden:** `core/smart/detection/**`, `core/smart/database/**`, `core/common/backup` serialization format, `core/common/intents/**`.

## Mandatory Gotchas
1. **Compose `8ms` Frame Budget:** Follow global `Android CLI` Compose rules (stable state models, `derivedStateOf`, avoid allocations in draw/measure). Do NOT add `material-icons-extended`; add lightweight custom Vector Drawables in `core/common/designsystem`.
2. **Respect `LookaheadScope` in `MenuWindowHost.kt`:** Keep `MainMenu` size transitions lookahead-aware (`AnimatedVisibility`, `AnimatedContent`) so WindowManager does not thrash/resize every frame. Preserve `LocalOverlayMenuWindow` and `Modifier.tutorialMonitored(...)`.
3. **Landscape Horizontal Pill + Mini-HUD (`S3.4`):** In Landscape (`LocalConfiguration.current.orientation == ORIENTATION_LANDSCAPE` / `displayOrientation`), switch `OverlayMenuButtonColumn` to a compact horizontal pill. Add a Collapse-to-Edge toggle (`alpha 0.35` capsule pinned to screen edge) displaying: live pulsing status dot + selected Counter badge (e.g. `112/251`) + current FPS; single tap pauses/resumes, long-press expands.
4. **Fix Issue #944 (`S3.4`):** Never inflate `LiveDebuggingPanel` inside touchable `MenuWindowHost` bounds where it eats game taps. Render live debug stats on a `ScreenOverlay(touchable = false)` layer (using `FLAG_NOT_TOUCHABLE` from `S1.2`).
5. **Quick Group Switcher & Ring-Buffer (`S3.5`):** Allow live toggling of `EventGroup` enabled state from a compact drawer off `MainMenu` WITHOUT stopping `MediaProjection` or re-opening full editor. Keep diagnostic log bounded to a fixed 30-entry ring buffer showing condition confidence vs threshold.
6. **Launcher & Backup M3 Polish (`S3.6`):** Store scenario tags/pins in DataStore keyed by scenario `databaseId` (ZERO Room schema edits). Show computed duration & group/event counts on scenario cards; replace literal `"Default name"` pre-fill with placeholder + auto-select; add last-backup timestamp & estimated size in Backup screen. Do NOT touch `kotlin-reflect`.
7. **Activity Dialogs vs. Overlay Content (Crash Guard):** `ChoiceDialog`, `DialogScaffold`, and `AlertDialogContent` in `core/common/designsystem` are **content containers**, NOT standalone dialog windows (`ChoiceDialog` contains `Column(Modifier.verticalScroll(...))`). NEVER render them directly inside an Activity screen that uses `verticalScroll` (throws `IllegalStateException: Vertically scrollable component was measured with an infinity maximum height constraints`). Inside `feature/launcher` / Activity screens, use Material 3 `AlertDialog(...)` directly (matching `DeleteScenarioDialog` and `ScenarioTagsDialog`) or wrap in `AlertDialogWindow(...)` / `androidx.compose.ui.window.Dialog`. Always wrap monospace CLI/ADB command text in `CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr)` so Arabic RTL does not anchor horizontal scroll at the end of the command.

## Verification Handoff (Run by Verifier Only)
- `python3 scripts/static_gate.py --mode strict --cpp-unlocked`
- `./gradlew :core:common:overlays:testFDroidDebugUnitTest :feature:overlay-config-smart:testFDroidDebugUnitTest :feature:launcher:testFDroidDebugUnitTest`
- `:smartautoclicker:compileFDroidReleaseKotlin` and Phase 3 `klickr-release-and-static-gate`.
