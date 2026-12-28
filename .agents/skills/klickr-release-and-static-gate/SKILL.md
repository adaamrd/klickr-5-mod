---
name: klickr-release-and-static-gate
description: Single-Gradle-Owner verification, R8 Release build (fDroid arm64-v8a), static_gate.py, 16 KB ELF/APK alignment, DT_NEEDED audit, V2/V3 signing via ORG_GRADLE_PROJECT env vars, and Drive + harness delivery for Klick'r 5.0.0-beta01 on Poco F6 (Android 16).
---

# Klick'r Release & Static Gate (Verifier ONLY)

## Trigger Scope
- **Use when:** Running `scripts/static_gate.py`, module unit tests, Gradle Lint (`lintFDroidDebug`) on modified modules, `assembleFDroidRelease`, `16 KB` / `DT_NEEDED` binary checks, APK signing, or copying verified builds and harness files to Drive.
- **Do NOT use when:** Writing feature code, refactoring UI, or editing C++ (Builders must NEVER run `./gradlew`).

## Ownership & Locks
- **Read/Verify:** Whole repo + `/content/klickr-5-mod/out/` + `/content/drive/MyDrive/Klickr_5_Mod_Builds/` + `/content/drive/MyDrive/Klickr_5_Mod_Backup/harness/`.
- **Forbidden:** Mutating feature logic during a verification pass; leaving `.jks` / `.keystore` / `keystore.env` inside `/content/klickr-5-mod/src`; committing `local.properties`; echoing passwords; pushing to GitHub.

## Mandatory Gotchas
1. **JDK 21 Container Warning Fix (REQUIRED):** Always run `export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"` before `./gradlew` so `jlink --version` does not break AGP `JdkImageTransform`.
2. **No Debug Illusion:** `assembleFDroidDebug` skips R8 and will miss `KotlinReflectionInternalError`, AIDL/Shizuku `UserService` stripping, and Conscrypt/BouncyCastle keep rules. Always finish each phase with `assembleFDroidRelease`.
3. **ABI Filter Mandatory:** Always pass `-PabiFilters=arm64-v8a` so OpenCV/NCNN compiles only for Poco F6.
4. **Safe Keystore & Signing (`set +x` + `trap`):** Use the persistent keystore at `/content/klickr-5-mod/keystore/klickr-mod.jks` (config in `/content/klickr-5-mod/keystore/keystore.env`, backed up to Drive). NEVER pass passwords via `-P` CLI flags (they leak to `ps`); export `ORG_GRADLE_PROJECT_signingStorePassword`, `ORG_GRADLE_PROJECT_signingKeyAlias`, and `ORG_GRADLE_PROJECT_signingKeyPassword` with `set +x`. Because `smartautoclicker/build.gradle.kts:97` hardcodes `./smartautoclicker.jks`, create a temporary symlink guarded by `trap 'rm -f smartautoclicker/smartautoclicker.jks' EXIT` and never edit `signingConfigs`.
5. **ALL `.so` 16 KB Check (`S2.3` & `S4.1`):** Every `.so` inside `lib/arm64-v8a/` MUST have ELF `LOAD` alignment `>= 0x4000` (`16384`) — explicitly including `libconscrypt_jni.so`, `libspake2.so` (if `libadb-android:3.1.1` fallback is used), `libomp.so`, `libopencv_*`, `libncnn.so`, and `libsmartautoclicker.so`.
6. **OpenMP `DT_NEEDED` Guardrail (`S4.1`):** When `NCNN_OPENMP=ON`, `readelf -d` MUST verify every non-system library in `DT_NEEDED` (especially `libomp.so`) is either packaged inside `lib/arm64-v8a/` in the APK AND `0x4000`-aligned, OR statically linked (`-static-openmp`) so runtime `dlopen` never fails.

## Verification Gate Commands (Execute in Order)
```bash
set +x
source /etc/profile.d/android-sdk.sh
export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"
cd /content/klickr-5-mod/src

# 1) Static source gate (pass --cpp-unlocked ONLY in Phase 4)
python3 scripts/static_gate.py --mode strict

# 2) Targeted unit tests + AGP lint on modified modules (0 errors required)
./gradlew <modified-module>:testFDroidDebugUnitTest <modified-module>:lintFDroidDebug

# 3) R8 Release build (arm64-v8a only) with env-based signing & trap-guarded symlink
(
  set -euo pipefail
  set +x
  trap 'rm -f /content/klickr-5-mod/src/smartautoclicker/smartautoclicker.jks' EXIT
  source /content/klickr-5-mod/keystore/keystore.env
  export ORG_GRADLE_PROJECT_signingStorePassword="${KS_PASS:-${SIGNING_STORE_PASSWORD:-}}"
  export ORG_GRADLE_PROJECT_signingKeyAlias="${KS_ALIAS:-${SIGNING_KEY_ALIAS:-}}"
  export ORG_GRADLE_PROJECT_signingKeyPassword="${KS_KEY_PASS:-${SIGNING_KEY_PASSWORD:-$ORG_GRADLE_PROJECT_signingStorePassword}}"
  ln -sfn /content/klickr-5-mod/keystore/klickr-mod.jks smartautoclicker/smartautoclicker.jks
  ./gradlew -PabiFilters=arm64-v8a :smartautoclicker:assembleFDroidRelease
)

# 4) Full binary gate: zipalign -c -P 16 4 + readelf -lW (0x4000) + readelf -d (DT_NEEDED) + apksigner verify + secret hygiene
APK="smartautoclicker/build/outputs/apk/fDroid/release/smartautoclicker-fDroid-arm64-v8a-release.apk"
python3 scripts/static_gate.py --mode strict --apk "$APK"
```

## Delivery Rule
Copy the verified signed APK to `/content/klickr-5-mod/out/` and `/content/drive/MyDrive/Klickr_5_Mod_Builds/`, mirror git-excluded harness files (`AGENTS.md`, `TASK.md`, `HANDOFF.md`, `scripts/static_gate.py`, `.agents/`) to `/content/drive/MyDrive/Klickr_5_Mod_Backup/harness/`, verify `sha256sum`, run `sync`, and report exact byte size + SHA-256 + exit codes.
