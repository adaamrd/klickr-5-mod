---
name: klickr-release-and-static-gate
description: Single-Gradle-Owner verification, compile-first Kotlin/test/lint gates, static_gate.py, GitHub Actions signed R8 release handoff, and optional local/Colab signing + 16 KB ELF/APK alignment and DT_NEEDED audit for Klick'r 5.0.0-beta01 on Poco F6 (Android 16).
---

# Klick'r Release & Static Gate (Verifier ONLY)

## Trigger Scope
- **Use when:** Running `scripts/static_gate.py`, compile-first checks, module unit tests, Gradle Lint (`lintFDroidDebug`), preparing a phase handoff for GitHub Actions (`build-mod-release.yml`), or (when a local keystore exists) building/signing `assembleFDroidRelease` and verifying `16 KB` / `DT_NEEDED` / `apksigner`.
- **Do NOT use when:** Writing feature code, refactoring UI, or editing C++ (Builders must NEVER run `./gradlew`).

## Ownership & Locks
- **Read/Verify:** Current repository root (and `out/` / Drive only when running locally in Colab).
- **Forbidden:** Mutating feature logic during a verification pass; editing `build-logic/` without explicit approval; leaving `.jks` / `.keystore` / `.jks.asc` / `keystore.env` inside the repo; committing `local.properties`; echoing passwords; force-pushing or pushing to `Nain57/Smart-AutoClicker`.

## Mandatory Gotchas
1. **Safe Toolchain Init (REQUIRED):** Always run `[ -f /etc/profile.d/android-sdk.sh ] && source /etc/profile.d/android-sdk.sh` (never bare `source` under `set -e` in case `/etc/profile.d/android-sdk.sh` was not created) and `export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` before `./gradlew`. If SDK/JDK is missing on a fresh Remote Agent VM, run `bash scripts/setup_remote_env.sh`.
2. **Compile-First & Cache Protection:** Always run `compileFDroidDebugKotlin` on modified modules BEFORE `testFDroidDebugUnitTest` or `lintFDroidDebug`. Never run `:smartautoclicker:lintFDroidDebug` inside intermediate fix loops—run it once at phase end (or defer to CI `run_lint=true`). Never edit `build-logic/` (invalidates the entire 30+ module cache); exclude conflicting deps inside the affected module's `build.gradle.kts`.
3. **ABI Filter & Maven 429 Mirror:** Always pass `-PabiFilters=arm64-v8a` on compile, test, lint, and release commands so OpenCV/NCNN targets Poco F6 only. If `repo.maven.apache.org` returns HTTP `429`, pass a temporary scratch `--init-script` in `/tmp` redirecting Maven Central to `https://maven-central.storage-download.googleapis.com/maven2/` (keep `gradlePluginPortal()` for `build-logic` `pluginManagement`) and delete it before pushing.
4. **No Debug Illusion:** `assembleFDroidDebug` skips R8 and will miss reflection, AIDL/Shizuku, and ProGuard keep issues. Every shipped phase MUST pass `assembleFDroidRelease -PabiFilters=arm64-v8a` + `static_gate.py --apk`.
5. **ALL `.so` 16 KB & `DT_NEEDED` Guardrail (`S4.1`):** Every `.so` inside `lib/arm64-v8a/` MUST have ELF `LOAD` alignment `>= 0x4000` (`16384`). When `NCNN_OPENMP=ON`, every non-system `DT_NEEDED` lib (especially `libomp.so`) MUST be packaged inside `lib/arm64-v8a/` AND `0x4000`-aligned, OR statically linked (`-static-openmp`).

## Verification Gate Commands (Execute in Order)
```bash
set -euo pipefail
set +x
[ -f /etc/profile.d/android-sdk.sh ] && source /etc/profile.d/android-sdk.sh
export ANDROID_HOME="${ANDROID_HOME:-$HOME/android-sdk}"
export PATH="${ANDROID_HOME}/build-tools/37.0.0:${PATH}"
export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"

# 1) Static source gate (pass --cpp-unlocked for Phase 4 and all post-Phase-4 passes since Phase 4 touched cpp/**)
python3 scripts/static_gate.py --mode strict --cpp-unlocked

# 2) Compile-first on modified modules (fail fast)
./gradlew -PabiFilters=arm64-v8a <modified-module>:compileFDroidDebugKotlin

# 3) Targeted unit tests on modified modules
./gradlew -PabiFilters=arm64-v8a <modified-module>:testFDroidDebugUnitTest

# 4) Optional phase-end lint on modified modules (skip :smartautoclicker:lintFDroidDebug during fix loops)
./gradlew -PabiFilters=arm64-v8a <modified-module>:lintFDroidDebug
```

## Release Signing & Delivery (Choose by Environment)

### Mode A — Antigravity Remote Agents (Default: No Keystore Mounted)
1. Do NOT search for `/content/klickr-5-mod/keystore/` or `/content/drive/`—they do not exist in the cloud sandbox.
2. Ensure `git status -s` is clean, `TASK.md` checkboxes and `HANDOFF.md` are updated, and `static_gate.py --mode strict` returned `PASS`.
3. Commit atomically (`slice(S3.x): ...`) and push to `origin` / `mod-5.0.0-beta01` (on `raadrd9/klickr-5-mod`).
4. Report ready for **GitHub Actions** workflow `.github/workflows/build-mod-release.yml` (`workflow_dispatch`, using encrypted `KEYSTORE_BASE64` and `SIGNING_*` secrets). For Phase 4, instruct the user/caller to set `cpp_unlocked=true`.
5. Only run a local unsigned/ephemeral `assembleFDroidRelease` inside Remote Agents if the user explicitly asks to test R8 before pushing; always delete any temporary `.jks` afterward via `trap`.

### Mode B — Local / Colab (Persistent Keystore Present)
Only when `klickr-mod.jks` and `keystore.env` exist locally outside the repo (e.g. `/content/klickr-5-mod/keystore/`):
```bash
(
  set -euo pipefail
  set +x
  KS_DIR="${KLICKR_KEYSTORE_DIR:-/content/klickr-5-mod/keystore}"
  trap 'rm -f smartautoclicker/smartautoclicker.jks' EXIT
  source "$KS_DIR/keystore.env"
  export ORG_GRADLE_PROJECT_signingStorePassword="${KS_PASS:-${SIGNING_STORE_PASSWORD:-}}"
  export ORG_GRADLE_PROJECT_signingKeyAlias="${KS_ALIAS:-${SIGNING_KEY_ALIAS:-}}"
  export ORG_GRADLE_PROJECT_signingKeyPassword="${KS_KEY_PASS:-${SIGNING_KEY_PASSWORD:-$ORG_GRADLE_PROJECT_signingStorePassword}}"
  ln -sfn "$KS_DIR/klickr-mod.jks" smartautoclicker/smartautoclicker.jks
  ./gradlew -PabiFilters=arm64-v8a :smartautoclicker:assembleFDroidRelease
)
APK="smartautoclicker/build/outputs/apk/fDroid/release/smartautoclicker-fDroid-arm64-v8a-release.apk"
python3 scripts/static_gate.py --mode strict --apk "$APK"
```
If running in Colab with Drive mounted, copy the verified signed APK to `/content/klickr-5-mod/out/` and `/content/drive/MyDrive/Klickr_5_Mod_Builds/`, verify `sha256sum`, and run `sync`.
