---
name: klickr-kotlin-engine-efootball
description: Maximize Kotlin detection/execution performance (frameGenerationId dirty-check, ScalingManager 16/64 align, Adaptive FPS) and build eFootball Mobile reliability features (Humanizer, Touch Grace Pause, Freeze Watchdog, Coin-Guard, Step-Confirm, Persistent Counters) without touching C++ or Room.
---

# Klick'r Kotlin Engine & eFootball Power Pack (Phase 3 Engine Track)

## Trigger Scope
- **Use when:** Implementing Phase 3 Engine slices (`S3.1–S3.3`) in `display`, `actions`, `processing`, and `settings`.
- **Do NOT use when:** Editing C++/CMake (Phase 4), Room schema (`core/smart/database`), or Launcher/Overlay Compose layouts.

## Module Ownership
- **Allowed:** `core/common/display`, `core/common/actions`, `core/smart/processing`, `core/common/settings` (DataStore configs).
- **Forbidden:** `core/smart/detection/src/main/cpp/**`, `core/smart/detection/src/CMakeLists.txt`, `core/smart/detection/build.gradle.kts`, `core/smart/database/**`, `feature/launcher/**`.

## Mandatory Gotchas
1. **Zero-Copy Dirty Frame Skip (`S3.1`):** Track a monotonic `frameGenerationId: Long` in `ImageReaderProxy` incrementing ONLY when `acquireLatestImage()` returns a fresh `Image` (never when returning cached `lastFrame`). In `DetectorEngine` / `ScenarioProcessor`, skip re-running `ScreenCondition` matching if `frameGenerationId` is unchanged—EXCEPT when a timer elapsed, counter/group state changed, held pointer needs check, or `Freeze Watchdog` tick fires.
2. **Adreno Row-Padding Bypass (`S3.1`):** In `ScalingManager.refreshScalingMetrics()`, round `scaledScreenSize.x` down/nearest to a multiple of `16` (or `64` when `>= 128`, clamped to display bounds) so `ImageReaderProxy.haveRowPadding()` becomes `false` and hits fast `directPixelsCopyTo`.
3. **Adaptive FPS (`S3.1`):** Drop polling from active rate (e.g. `15 FPS` or scenario `computeRate`) down to idle (`3 FPS`) after `2s` of unchanged `frameGenerationId` + no actions; snap back to active immediately on any new frame or executed action.
4. **Humanizer Continued-Stroke Invariant (`S3.2`):** Keep `RandomExt.kt:29-31` intact—apply Gaussian XY offset (`±8..24px`) and `%` duration/pause jitter ONCE when resolving points so Android never rejects a continued stroke. Implement subtle Quadratic Bezier mid-point curvature in `AndroidGestureBuilderImpl` cleanly within `GestureDescription` bounds. Store `HumanizerProfile` in DataStore.
5. **Human Touch Grace Pause (`S3.2`):** Extend `UserTouchWatcher` to observe during active detection (not only `HeldPointer`). Gate triggers with BOTH `event.isFromUser()` (`getToolType(0) != TOOL_TYPE_UNKNOWN`) AND an `ownGestureWindow` guard (`event.eventTime > lastDispatchedGestureEndUptimeMs + 80L`) so Klick'r NEVER pauses on its own injected clicks.
6. **eFootball Loop Reliability (`S3.3`):**
   - **Freeze Watchdog:** Lightweight `16×16` sampled pixel grid hash on the scaled `Bitmap` (zero extra `Bitmap` allocation); if identical for `T` sec (configurable, e.g. 30–60s), enable designated recovery group or pause with alert.
   - **Step-Confirm (Wait-Until-Gone) & Abort-Chain:** Optional per-event/global guard preventing double-clicks during server lag until trigger condition clears (bounded by `maxWaitMs`) and aborting remaining actions in a chain if Watchdog/Coin-Guard trips.
   - **Safety/Coin-Guard & Persistent Counters:** Auto-stop + vibration/notification on target counter cap or guard condition; checkpoint selected counters to DataStore so restarts resume at `142/251`.

## Verification Handoff (Run by Verifier Only)
- `python3 scripts/static_gate.py`
- `./gradlew :core:common:display:testFDroidDebugUnitTest :core:common:actions:testFDroidDebugUnitTest :core:smart:processing:testFDroidDebugUnitTest`
