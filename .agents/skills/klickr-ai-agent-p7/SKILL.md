---
name: klickr-ai-agent-p7
description: Blueprint for Phase 7 (:core:common:ai-agent) — silent Accessibility takeScreenshot(), UI-Tree offline routine engine, Set-of-Mark (SoM) renderer, zero-dependency BYOK HTTP API client (Gemini/OpenAI/Termux), Snapshot-to-Scenario, loopback bridge + ADB Broadcast, and floating Agent overlay.
---

# Klick'r Phase 7 — AI Agent, Offline UI-Tree & Loopback Bridge

## Trigger Scope
- **Use when:** Implementing Phase 7 (`S7.1–S7.4`) AFTER Phase 6 is merged, verified, and green on GitHub Actions.
- **Do NOT use when:** Running Phase 6 or modifying `core/smart/detection/**` C++.

## Core Architecture Constraints
1. **Zero Heavy Native Dependencies:**
   - Do NOT bundle `LiteRT-LM`, `ONNX Runtime`, `OkHttp`, `Retrofit`, or `NanoHTTPD` unless explicitly approved.
   - Use `java.net.HttpURLConnection` / `javax.net.ssl.HttpsURLConnection` for BYOK API calls (supports `$0` Gemini AI Studio, Groq, OpenRouter, and offline local `Termux` `llama.cpp`/`Ollama` on loopback `127.0.0.1` port `11434`, path `/v1/chat/completions`).
   - Use a minimal `java.net.ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"))` for the optional loopback bridge.
2. **Security & Privacy Boundaries:**
   - Loopback bridge MUST be **OFF by default**, bound strictly to `127.0.0.1`, and require a random 32-byte hex `Authorization: Bearer <token>` header.
   - Never log or export the user's API key or bearer token in `dumpsys`, `logcat`, `settings.json`, or `HANDOFF.md`.
   - Add `android.permission.INTERNET` and `network_security_config.xml` allowing cleartext strictly to `127.0.0.1` / `localhost` (keep HTTPS mandatory for all external hosts).
3. **Android 11–16 `takeScreenshot()` Rate Limit:**
   - Always enforce a `SystemClock.elapsedRealtime()` floor (`>= 1_000L` ms) between calls and handle `ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT` (`3`) gracefully by returning the cached screenshot or waiting/retrying with backoff.
   - Always call `HardwareBuffer.close()` in `finally` after `Bitmap.wrapHardwareBuffer(...)` + `copy(ARGB_8888, false)`.
4. **UI-Tree & Set-of-Mark (SoM):**
   - `UI-Tree` offline routines (`tapText`, `tapId`, `typeText`, `back`, `home`, `waitForText`, `waitMs`) work for standard Android apps/settings/browsers (note: Unity/Unreal games like `eFootball` do not expose real `AccessibilityNodeInfo` trees and stay on OpenCV/OCR).
   - Prune invisible/zero-area nodes, cap at `80–120` interactive elements, and draw high-contrast numbered bounding boxes (`[1]`, `[2]`, ...) onto a scaled copy (`maxSide = 1080`, JPEG quality `70`) before sending to VLM APIs.
5. **Live Agent Safety:**
   - Hard cap `maxSteps` (default `15`, configurable `1..50`), per-request timeout (`25s`), strict JSON action schema validation, and a persistent floating **Emergency Stop** button.
