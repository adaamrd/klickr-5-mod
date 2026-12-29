# Klick'r 5.0.0-beta01 Mod — AGENTS.md

## 1. Workspace & Target Hardware
- **Repo:** `raadrd9/klickr-5-mod` (branch `mod-5.0.0-beta01`, upstream base `ea4d2be`). Runs from current git root on **Antigravity Remote Agents** (cloud VM), **GitHub Actions** (`ubuntu-latest`), or **Colab** (`/content/klickr-5-mod/src`).
- **Deliverables:** Signed release APKs are built via GitHub Actions (`.github/workflows/build-mod-release.yml` using encrypted `GitHub Secrets`). On Remote Agents (no keystore or Drive mounted), verify code/tests, update `TASK.md`/`HANDOFF.md`, push commits, and hand off release signing to GitHub Actions.
- **Target Device:** Poco F6 Global — **Android 16 (API 36), HyperOS, `arm64-v8a`, Non-Root, 16 KB (`0x4000`) alignment mandatory**.
- **Toolchain (run before any Gradle/SDK command):**
  - `[ -f /etc/profile.d/android-sdk.sh ] && source /etc/profile.d/android-sdk.sh`
  - `export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` *(prevents JDK 21 container warnings from breaking AGP `JdkImageTransform`)*.
  - If JDK 21 or Android SDK (`android-37.2`, `build-tools;37.0.0`, `ndk;28.2.13676358`, `cmake;3.22.1`) is missing in a fresh VM, run `bash scripts/setup_remote_env.sh` first (also configured in `.agents/environment.json`).

## 2. Active Hard Locks (Enforced by `scripts/static_gate.py`)
- **`CPP_LOCK = LOCKED`** (Phases 1–3): NEVER edit `core/smart/detection/src/main/cpp/**`, `core/smart/detection/src/CMakeLists.txt`, or `core/smart/detection/build.gradle.kts`. Unlocks ONLY in Phase 4.
- **`SCHEMA_LOCK = LOCKED`** (Phases 1–4): Keep `DATABASE_VERSION = 29` and backup JSON backward compatibility. Store all new mod settings/tags/checkpoints in DataStore (`core/common/settings`).
- **`APP_ID_LOCK = com.buzbuz.smartautoclicker`**: NEVER alter `originalApplicationId` (`core/smart/detection/src/main/cpp/utils/correction.hpp` silently freezes frame updates after 10 min if changed).
- **`KOTLIN_REFLECT_POLICY = KEEP`**: Do NOT remove `libs.kotlin.reflect` or rewrite `core/common/intents`. Prevent R8 reflection crashes by banning `::` callable references inside `data class`es.
- **`I18N_LINT_RULE`**: Every new English-only string added to `values/strings.xml` MUST include `translatable="false"` to prevent `MissingTranslation` failures in `lintFDroidDebug`.
- **`FLAVOR_LOCK = fDroid + -PabiFilters=arm64-v8a`**: Source-first Kotlin/Compose only (NO Smali repacking, NO PlayStore ads/billing, NO `material-icons-extended`, `Coil`, `ML Kit`, or `mrmans0n/compose-rules`).
- **`SECRET_HYGIENE = STRICT`**: NEVER commit, print, or leave untracked `.jks`, `.keystore`, `.jks.asc`, or `keystore.env` inside the repo, and NEVER commit `local.properties`. On `raadrd9/klickr-5-mod`, pushing verified slice commits to `mod-5.0.0-beta01` (or a PR branch) is allowed; NEVER force-push or push to `Nain57/Smart-AutoClicker`.

## 3. Progressive Disclosure Skills (`.agents/skills/`)
Load ONLY the skill matching your current slice; rely on `Android CLI` for general Compose / `8ms frame budget` rules and `code-review` for diff audits.
1. `klickr-release-and-static-gate` — Verifier ONLY: `static_gate.py`, compile-first/test/lint commands, cloud handoff to `build-mod-release.yml`, and local/Colab signing + `16 KB` / `DT_NEEDED` / `apksigner` checks.
2. `klickr-bugs-and-hyperos-auth` — Phases 1–2 (completed): R8/reflection fixes, `#1140`, `#1128`, `DirectDownload`, `MediaProjection` API 36, HyperOS Auto-Accessibility (`:core:common:adb-auth`).
3. `klickr-overlay-and-m3-ui` — Phase 3 UI (`S3.4–S3.6`): Landscape Horizontal Pill, collapsible `Mini-HUD`, touch-through `LiveDebuggingPanel` (`#944`), Quick Group Switcher, Ring-Buffer log, Launcher/Backup M3 polish.
4. `klickr-kotlin-engine-efootball` — Phase 3 Engine (`S3.1–S3.3`): `frameGenerationId` dirty-check, `ScalingManager` 16/64 align, `Adaptive FPS`, `Humanizer`, `UserTouchWatcher` Grace Pause (`ownGestureWindow`), `Freeze Watchdog`, `Coin-Guard`, `Step-Confirm`, `Persistent Counters`.
5. `klickr-native-cpp-turbo` — Phase 4 ONLY (locked until `CPP_LOCK=UNLOCKED`): OpenCV `4.14.0`, NCNN `20261020`, `NEON/FP16/OpenMP` (`INT8=OFF`), `DT_NEEDED`/`libomp.so` audit, HSV ROI, Digits-Only OCR.
6. `klickr-power-automation-p6` — Phase 6 (`S6.1–S6.5`, Kotlin-only): `PROJECT_MEDIA`, `canTakeScreenshot`, `settings.json` + direct JSON import + AI schema copy, Multi-User Shizuku Sync (`User 0` -> secondary spaces), Volume-Down toggle, `Humanizer` presets, collapsible Engine cards, `Persistent Counters`/`recoveryGroupId` UI, contrast & BiDi fixes.
7. `klickr-ai-agent-p7` — Phase 7 (`S7.1–S7.4`, Kotlin-only): `:core:common:ai-agent` (zero native `.so`), silent `takeScreenshot()`, `UI-Tree` offline routines, `Set-of-Mark`, BYOK `OpenAI/Gemini/Termux` HTTP API, `Snapshot-to-Scenario`, loopback bridge + `ADB Broadcast`, floating Agent overlay.

## 4. `/swarm`, Model Routing & Build-Speed Rules
- **`Single-Gradle-Owner`:** ONLY the designated **Verifier (`Hydrogen xhigh`)** may invoke `./gradlew`. Builders MUST NEVER run `./gradlew` in parallel. (`gradle.properties` sets `-Xmx4096M`, `org.gradle.caching=true`, `org.gradle.parallel=true`, `org.gradle.workers.max=2`.)
- **Compile-First (Fail-Fast):** Always run `compileFDroidDebugKotlin` on modified modules BEFORE `testFDroidDebugUnitTest` or `lintFDroidDebug`. Always pass `-PabiFilters=arm64-v8a`.
- **Protect the Gradle Cache:** NEVER edit `build-logic/` unless explicitly instructed (it invalidates the entire 30+ module cache). Place dependency exclusions inside the affected module's `build.gradle.kts`. Do NOT run `:smartautoclicker:lintFDroidDebug` during intermediate fix rounds—run it once at phase end (or defer to CI).
- **Role Split (Anti-Hallucination):**
  - **Scout & Verifier (`Hydrogen xhigh`):** Scout reads exact target files/symbols into slice `CONTEXT` before each wave. Verifier runs `code-review`, `scripts/static_gate.py --mode strict`, compile-first checks, targeted unit tests, and phase-end lint/handoff.
  - **Parallel Builders (`Helium high/xhigh`, NEVER `low`):** Work strictly on disjoint files after **Interface Lock** (shared interfaces/contracts committed first; never share Hilt modules across parallel builders).
  - **Coordinator:** Enforces `TASK.md` (`GOAL / CONTEXT / DON'T TOUCH / DONE MEANS / IF STUCK`), caps review cycles at **max 2–3 rounds**, respects the **512K context cap**, and commits each passing slice atomically (`slice(S3.1): ...`).

## 5. Incremental Execution & Error Recovery
- **Atomic Slices Only:** Never bundle multiple slices into one edit/commit. Keep diffs surgical and non-destructive. NEVER weaken or delete existing unit test assertions.
- **No Debug Illusion:** Debug builds disable R8 and NEVER prove release safety. Every shipped phase MUST pass `assembleFDroidRelease -PabiFilters=arm64-v8a` + `static_gate.py --apk` (via GitHub Actions `build-mod-release.yml` or local/Colab when keystore is mounted).
- **2-Attempt Recovery Rule:** If a fix or build fails twice on the same root cause, STOP looping—log exact error, hypothesis, and file state in `HANDOFF.md`, run `/clear` (or escalate to `Hydrogen xhigh`), and re-approach from verified facts.
- **Honest Reporting:** Report exact modified files, `git diff --stat`, commit SHAs, command exit codes, `static_gate.py` output verbatim, and (when an APK is built) exact byte size and `SHA-256`.
