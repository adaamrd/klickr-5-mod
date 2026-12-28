---
name: klickr-native-cpp-turbo
description: Phase 4 ONLY (requires CPP_LOCK=UNLOCKED): Upgrade OpenCV 4.14.0 & NCNN 20261020, unlock ARM NEON + FP16 + OpenMP (INT8=OFF), enforce DT_NEEDED/libomp.so 16 KB safety, optimize HSV ROI crop, add HSV ColorMatcher and Digits-Only OCR.
---

# Klick'r Native C++ Turbo Engine (Phase 4 ONLY)

## Trigger Scope
- **Use when:** `CPP_LOCK` is explicitly set to `UNLOCKED` for Phase 4 (`S4.1–S4.2`).
- **Do NOT use when:** Working on Phases 1, 2, or 3 (`CPP_LOCK=LOCKED`). Touching any file here invalidates the 12–18 min Colab CMake cache.

## Module Ownership
- **Allowed:** `core/smart/detection/build.gradle.kts`, `core/smart/detection/src/CMakeLists.txt`, `core/smart/detection/src/main/cpp/**`, `core/smart/detection/src/main/java/**`, `gradle/libs.versions.toml` (`openCv` and `ncnn` version lines ONLY), plus Kotlin OCR throttle hook in `core/smart/processing/.../ConditionsVerifier.kt`.
- **Forbidden:** `core/smart/database/**`, `feature/launcher/**`, `smartautoclicker/build.gradle.kts` `applicationId` (`APP_ID_LOCK`).

## Mandatory Gotchas
1. **Upgrade Versions (`S4.1`):** Bump `openCv = "4.14.0"` and `ncnn = "20261020"` in `gradle/libs.versions.toml` (`buzbuz-sourceDownload` auto-replaces `src/release/{opencv,ncnn}` via `version.txt`). Keep `-PabiFilters=arm64-v8a` and `-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON`.
2. **CMake Turbo Flags (`S4.1`):**
   - Set `-DCV_DISABLE_OPTIMIZATION=OFF` (unlocks `ARM NEON / ASIMD` in OpenCV).
   - Set `-DNCNN_FP16=ON` and `-DNCNN_OPENMP=ON`.
   - **KEEP `-DNCNN_INT8=OFF`** (bundled PaddleOCR models are FP32/FP16; INT8 adds bloat with zero gain).
   - In `text_detector.cpp` & `alphabet_recognizer.cpp`, enable `opt.use_fp16_packed = true`, `opt.use_fp16_storage = true`, `opt.use_fp16_arithmetic = true`, and cap `opt.num_threads = 2` (or configurable `2..4`, never saturating all 8 cores while eFootball runs).
3. **MANDATORY OpenMP `DT_NEEDED` Guardrail (`S4.1`):**
   - After building `assembleFDroidRelease`, inspect `readelf -d` on EVERY `.so` inside `lib/arm64-v8a/` in the APK.
   - Any non-Android-system library listed in `DT_NEEDED` (especially `libomp.so`) MUST either:
     1. Be physically packaged inside `lib/arm64-v8a/` in the APK **AND** pass `readelf -lW` `0x4000` (`16 KB`) LOAD alignment, **OR**
     2. Be statically linked into the shared lib (`-static-openmp`) so `libomp.so` disappears from `DT_NEEDED` completely.
   - Failing this causes instant runtime `UnsatisfiedLinkError: dlopen failed: library "libomp.so" not found` on Poco F6.
4. **Targeted C++ Optimizations (`S4.2`):**
   - **`template_matcher.cpp` + `detection_image.cpp`:** Convert ONLY `colorMat(resultArea)` to HSV instead of converting the entire screen via `getHsvMat()`.
   - **`color_matcher.cpp`:** Add optional HSV tolerance + matched-pixel-ratio mode alongside legacy RGB mean (preserve full backward compatibility).
   - **`text_matcher.cpp` / `alphabet_recognizer.cpp`:** Add `Digits-Only` whitelist (`0-9:+-,.`) for `matchNumber` + add a Kotlin-side OCR min-interval throttle (e.g. `500ms`) in `ConditionsVerifier.kt`.
5. **Anti-Tamper Guardrail:** NEVER break `correction.hpp` (`APP_ID_LOCK = com.buzbuz.smartautoclicker`).

## Verification Handoff (Run by Verifier Only)
- `python3 scripts/static_gate.py --cpp-unlocked`
- `klickr-release-and-static-gate`: `assembleFDroidRelease -PabiFilters=arm64-v8a` + `python3 scripts/static_gate.py --cpp-unlocked --apk <signed_apk>` (confirms `zipalign -P 16`, `0x4000` on ALL `.so`, and zero missing `DT_NEEDED` libs).
