# Klick'r 5.0.0-beta01 Mod — AGENTS.md

## 1. Workspace & Target Hardware
- **Repo:** `/content/klickr-5-mod/src` (branch `mod-5.0.0-beta01`, upstream base `ea4d2be`)
- **Reference APK:** `/content/klickr-5-mod/apk/smartautoclicker-5.0.0-beta01-fDroid-arm64-v8a-release.apk`
- **Deliverables:** `/content/klickr-5-mod/out/` + `/content/drive/MyDrive/Klickr_5_Mod_Builds/`
- **Target Device:** Poco F6 Global — **Android 16 (API 36), HyperOS, `arm64-v8a`, Non-Root, 16 KB (`0x4000`) alignment mandatory**.
- **Toolchain (run BOTH lines before any Gradle/SDK command):**
  - `source /etc/profile.d/android-sdk.sh`
  - `export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` *(required so JDK `21.0.13.1` `jlink --version` does not emit container warnings that break AGP `JdkImageTransform`)*.
  - SDK stack: JDK 21, `/opt/android-sdk` (`platforms;android-37.2`, `build-tools;37.0.0`, `ndk;28.2.13676358`, `cmake;3.22.1`), `zipalign` (`-P 16`), `apksigner`, `readelf`.

## 2. Active Hard Locks (Enforced by `scripts/static_gate.py`)
- **`CPP_LOCK = LOCKED`** (Phases 1–3): NEVER edit `core/smart/detection/src/main/cpp/**`, `core/smart/detection/src/CMakeLists.txt`, or `core/smart/detection/build.gradle.kts`. Unlocks ONLY in Phase 4.
- **`SCHEMA_LOCK = LOCKED`** (Phases 1–4): Keep `DATABASE_VERSION = 29` and backup JSON backward compatibility. Store all new mod settings/tags/checkpoints in DataStore (`core/common/settings`).
- **`APP_ID_LOCK = com.buzbuz.smartautoclicker`**: NEVER alter `originalApplicationId` (`core/smart/detection/src/main/cpp/utils/correction.hpp` silently freezes frame updates after 10 min if changed).
- **`KOTLIN_REFLECT_POLICY = KEEP`**: Do NOT remove `libs.kotlin.reflect` or rewrite `core/common/intents`. Prevent R8 reflection crashes by banning `::` callable references inside `data class`es.
- **`I18N_LINT_RULE`**: Every new English-only string added to `values/strings.xml` MUST include `translatable="false"` to prevent `MissingTranslation` failures in `lintFDroidDebug`.
- **`FLAVOR_LOCK = fDroid + -PabiFilters=arm64-v8a`**: Source-first Kotlin/Compose only (NO Smali repacking, NO PlayStore ads/billing, NO `material-icons-extended`, `Coil`, `ML Kit`, or `mrmans0n/compose-rules`).
- **`SECRET_HYGIENE = LOCAL_ONLY`**: NEVER commit or leave untracked `.jks`, `.keystore`, or `keystore.env` inside `/content/klickr-5-mod/src`, and NEVER commit `local.properties`. NEVER push to GitHub unless explicitly approved by user.

## 3. Progressive Disclosure Skills (`.agents/skills/`)
Load ONLY the skill matching your current slice; rely on global `Android CLI` for general Compose / `8ms frame budget` rules and global `code-review` for diff audits.
1. `klickr-release-and-static-gate` — Verifier ONLY: `static_gate.py`, `assembleFDroidRelease` (`ORG_GRADLE_PROJECT_signing*` + `trap` symlink), `16 KB` (`zipalign` + `readelf -lW`), `DT_NEEDED` (`readelf -d`), `apksigner`, Drive & `harness/` sync.
2. `klickr-bugs-and-hyperos-auth` — Phases 1–2: R8/reflection fixes, `#1140`, `#1128`, `DirectDownload` fix, `MediaProjection` API 36, HyperOS Auto-Accessibility (`:core:common:adb-auth`, `WRITE_SECURE_SETTINGS` Append-Only, Shizuku `13.1.5` + AIDL, Wireless Pairing via `libadb-android:5c2acd4a0b` + `conscrypt 2.10.0`).
3. `klickr-overlay-and-m3-ui` — Phase 3 UI: Landscape Horizontal Pill, collapsible `Mini-HUD`, touch-through `LiveDebuggingPanel` (`#944`), Quick Group Switcher, Ring-Buffer log, Launcher/Backup M3 polish.
4. `klickr-kotlin-engine-efootball` — Phase 3 Engine: `frameGenerationId` dirty-check, `ScalingManager` 16/64 align, `Adaptive FPS`, `Humanizer`, `UserTouchWatcher` Grace Pause (`ownGestureWindow`), `Freeze Watchdog`, `Coin-Guard`, `Step-Confirm`, `Persistent Counters`.
5. `klickr-native-cpp-turbo` — Phase 4 ONLY (locked until `CPP_LOCK=UNLOCKED`): OpenCV `4.14.0`, NCNN `20261020`, `NEON/FP16/OpenMP` (`INT8=OFF`), `DT_NEEDED`/`libomp.so` audit, HSV ROI, Digits-Only OCR.

## 4. `/swarm` & Model Routing Rules
- **Colab RAM Protection (`Single-Gradle-Owner`):** Colab has `~11.35 GB` RAM; one Gradle + Kotlin daemon uses `~4.5 GB`. ONLY the designated **Verifier (`Hydrogen xhigh`)** may invoke `./gradlew`. Builders MUST NEVER run `./gradlew` in parallel.
- **Role Split (Anti-Hallucination):**
  - **Scout & Verifier (`Hydrogen xhigh`):** Low hallucination (`8%`). Before each parallel wave, Scout reads exact target files/symbols into slice `CONTEXT`. After Builders finish, Verifier runs `code-review`, `scripts/static_gate.py`, unit tests, `lintFDroidDebug`, and `assembleFDroidRelease`.
  - **Parallel Builders (`Helium high/xhigh`, NEVER `low`):** Work strictly on disjoint files after **Interface Lock** (shared interfaces/contracts committed first; never share Hilt modules across parallel builders).
  - **Coordinator:** Enforces `TASK.md` (`GOAL / CONTEXT / DON'T TOUCH / DONE MEANS / IF STUCK`), caps review cycles at **max 2–3 rounds**, respects the **512K context cap**, and commits each passing slice atomically (`slice(S2.1): ...`).

## 5. Incremental Execution & Error Recovery
- **Atomic Slices Only:** Never bundle multiple slices into one edit/commit. Keep diffs surgical and non-destructive. NEVER weaken or delete existing unit test assertions.
- **No Debug Illusion:** Debug builds disable R8 and NEVER prove release safety. Every Phase gate MUST build and verify `assembleFDroidRelease -PabiFilters=arm64-v8a`.
- **2-Attempt Recovery Rule:** If a fix or build fails twice on the same root cause, STOP looping—log exact error, hypothesis, and file state in `HANDOFF.md`, run `/clear` (or escalate to `Hydrogen xhigh`), and re-approach from verified facts.
- **Honest Reporting:** Report exact modified files, `git diff --stat`, command exit codes, APK size, `SHA-256`, and `static_gate.py` output verbatim.
