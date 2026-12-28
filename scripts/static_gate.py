#!/usr/bin/env python3
"""
Static & Binary Release Gate for Klick'r 5.0.0-beta01 Custom Mod (Poco F6 / Android 16).

Checks:
  1. AGENTS.md budget (<= 150 lines, < 24 KB)
  2. CPP_LOCK (blocks C++/CMake/detection gradle edits unless --cpp-unlocked)
  3. SCHEMA_LOCK (enforces DATABASE_VERSION == 29)
  4. APP_ID_LOCK (enforces original applicationId == com.buzbuz.smartautoclicker for correction.hpp)
  5. Conscrypt version guard (forbids conscrypt-android < 2.8.0)
  6. Secret hygiene (blocks tracked .jks / .keystore / local.properties)
  7. R8 callable-reference guard (bans ::methodRef passed into data class constructors)
  8. Optional --apk binary gate:
       - zipalign -c -P 16 4
       - readelf -lW: ALL .so LOAD segments aligned >= 0x4000 (16 KB)
       - readelf -d: ALL non-system DT_NEEDED libs (e.g. libomp.so) present in APK lib/arm64-v8a/
       - apksigner verify --verbose
"""

from __future__ import annotations

import argparse
import hashlib
import os
import re
import shutil
import subprocess
import sys
import tempfile
import zipfile
from pathlib import Path

BASE_COMMIT = "ea4d2be"
MAX_AGENTS_LINES = 150
MAX_AGENTS_BYTES = 24 * 1024
EXPECTED_DB_VERSION = 29
EXPECTED_APP_ID = "com.buzbuz.smartautoclicker"
MIN_CONSCRYPT_VERSION = (2, 8, 0)

CPP_PROTECTED_PATHS = (
    "core/smart/detection/src/main/cpp/",
    "core/smart/detection/src/CMakeLists.txt",
    "core/smart/detection/build.gradle.kts",
)

# Standard Android Bionic / NDK system shared libraries present on Android 16 arm64-v8a.
# Note: libc++_shared.so and libomp.so are intentionally NOT system libs; they MUST be
# packaged inside lib/arm64-v8a/ or statically linked.
ANDROID_SYSTEM_LIBS = {
    "libc.so",
    "libm.so",
    "libdl.so",
    "liblog.so",
    "libandroid.so",
    "libjnigraphics.so",
    "libz.so",
    "libEGL.so",
    "libGLESv1_CM.so",
    "libGLESv2.so",
    "libGLESv3.so",
    "libvulkan.so",
    "libOpenSLES.so",
    "libOpenMAXAL.so",
    "libmediandk.so",
    "libcamera2ndk.so",
    "libnativewindow.so",
    "libsync.so",
    "libaaudio.so",
    "libamidi.so",
    "libbinder_ndk.so",
    "libicu.so",
    "libneuralnetworks.so",
    "libstdc++.so",
}


def run_cmd(cmd: list[str], cwd: Path) -> subprocess.CompletedProcess[str]:
    return subprocess.run(cmd, cwd=cwd, text=True, capture_output=True)


def extract_balanced(text: str, open_idx: int) -> str:
    depth = 0
    in_str = False
    escape = False
    for idx in range(open_idx, len(text)):
        ch = text[idx]
        if in_str:
            if escape:
                escape = False
            elif ch == "\\":
                escape = True
            elif ch == '"':
                in_str = False
            continue
        if ch == '"':
            in_str = True
        elif ch == "(":
            depth += 1
        elif ch == ")":
            depth -= 1
            if depth == 0:
                return text[open_idx + 1 : idx]
    return ""


def parse_semver(ver: str) -> tuple[int, ...]:
    nums = re.findall(r"\d+", ver)
    return tuple(int(n) for n in nums[:3]) if nums else (0, 0, 0)


def check_agents_budget(root: Path) -> tuple[bool, str]:
    agents = root / "AGENTS.md"
    if not agents.exists():
        return False, "AGENTS.md missing"
    raw = agents.read_bytes()
    lines = raw.decode("utf-8", errors="replace").splitlines()
    ok = len(lines) <= MAX_AGENTS_LINES and len(raw) < MAX_AGENTS_BYTES
    return ok, f"lines={len(lines)}/{MAX_AGENTS_LINES}, bytes={len(raw)}/{MAX_AGENTS_BYTES}"


def check_cpp_lock(root: Path, unlocked: bool) -> tuple[bool, str]:
    if unlocked:
        return True, "CPP_LOCK explicitly unlocked (--cpp-unlocked)"
    changed: set[str] = set()
    # Compare working tree + commits since base commit if available
    base_check = run_cmd(["git", "rev-parse", "--verify", BASE_COMMIT], root)
    if base_check.returncode == 0:
        diff = run_cmd(["git", "diff", "--name-only", BASE_COMMIT], root)
        changed.update(l.strip() for l in diff.stdout.splitlines() if l.strip())
    status = run_cmd(["git", "status", "--porcelain"], root)
    for line in status.stdout.splitlines():
        if len(line) > 3:
            changed.add(line[3:].strip().split(" -> ")[-1])

    violations = [
        p for p in sorted(changed)
        if any(p == prot or p.startswith(prot) for prot in CPP_PROTECTED_PATHS)
    ]
    if violations:
        return False, f"Protected C++/CMake files modified while CPP_LOCK=LOCKED: {violations}"
    return True, "0 protected C++/CMake files modified"


def check_schema_lock(root: Path) -> tuple[bool, str]:
    db_info = root / "core/smart/database/src/main/java/com/buzbuz/smartautoclicker/core/database/DatabaseInfo.kt"
    if not db_info.exists():
        return False, "DatabaseInfo.kt not found"
    m = re.search(r"const\s+val\s+DATABASE_VERSION\s*=\s*(\d+)", db_info.read_text(encoding="utf-8"))
    if not m:
        return False, "DATABASE_VERSION constant not found"
    ver = int(m.group(1))
    return ver == EXPECTED_DB_VERSION, f"DATABASE_VERSION={ver} (expected {EXPECTED_DB_VERSION})"


def check_app_id_lock(root: Path) -> tuple[bool, str]:
    app_gradle = root / "smartautoclicker/build.gradle.kts"
    if not app_gradle.exists():
        return False, "smartautoclicker/build.gradle.kts not found"
    txt = app_gradle.read_text(encoding="utf-8")
    m = re.search(r'applicationId\s*=\s*"([^"]+)"', txt)
    if not m:
        return False, "applicationId declaration not found in obfuscationConfig.setup"
    found = m.group(1)
    return found == EXPECTED_APP_ID, f'applicationId="{found}" (expected "{EXPECTED_APP_ID}")'


def check_conscrypt_version(root: Path) -> tuple[bool, str]:
    hits: list[str] = []
    bad: list[str] = []
    for path in list(root.rglob("*.toml")) + list(root.rglob("*.gradle.kts")):
        if "build/" in str(path):
            continue
        txt = path.read_text(encoding="utf-8", errors="ignore")
        # Direct coordinate: org.conscrypt:conscrypt-android:X.Y.Z
        for m in re.finditer(r"org\.conscrypt:conscrypt-android:([0-9A-Za-z._-]+)", txt):
            ver = m.group(1)
            hits.append(f"{path.relative_to(root)}:{ver}")
            if parse_semver(ver) < MIN_CONSCRYPT_VERSION:
                bad.append(f"{path.relative_to(root)} -> {ver} (< 2.8.0)")
        # Version catalog entry: conscrypt = "X.Y.Z"
        if path.name == "libs.versions.toml":
            for m in re.finditer(r'conscrypt\w*\s*=\s*"([^"]+)"', txt, re.I):
                ver = m.group(1)
                hits.append(f"{path.relative_to(root)}:{ver}")
                if parse_semver(ver) < MIN_CONSCRYPT_VERSION:
                    bad.append(f"{path.relative_to(root)} -> {ver} (< 2.8.0)")
    if bad:
        return False, f"Forbidden Conscrypt version (< 2.8.0 / broken 16 KB): {bad}"
    return True, f"Conscrypt versions OK ({hits or 'none declared yet'})"


def check_secret_hygiene(root: Path) -> tuple[bool, str]:
    res = run_cmd(["git", "ls-files"], root)
    tracked = [l.strip() for l in res.stdout.splitlines() if l.strip()]
    forbidden_tracked = [
        f for f in tracked
        if f.endswith(".jks")
        or f.endswith(".keystore")
        or Path(f).name in {"local.properties", "keystore.env"}
    ]

    # Also catch untracked/git-excluded keystores, keystore.env, or leftover symlinks inside repo tree
    forbidden_worktree: list[str] = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = [d for d in dirnames if d not in {".git", "build", ".gradle", ".cxx"}]
        for fname in filenames:
            if fname.endswith(".jks") or fname.endswith(".keystore") or fname == "keystore.env":
                full = Path(dirpath) / fname
                forbidden_worktree.append(str(full.relative_to(root)))

    if forbidden_tracked or forbidden_worktree:
        parts = []
        if forbidden_tracked:
            parts.append(f"tracked={forbidden_tracked}")
        if forbidden_worktree:
            parts.append(f"worktree={sorted(set(forbidden_worktree))}")
        return False, f"Forbidden secret/keystore files found: {', '.join(parts)}"
    return True, "0 keystores, keystore.env, or tracked local.properties in repo"


def check_r8_callable_refs(root: Path) -> list[str]:
    dc_start = re.compile(r"\bdata\s+class\s+(\w+)\s*(?:<[^>]*>\s*)?\(")
    func_dcs: dict[str, tuple[str, int]] = {}
    kt_files = [
        p for p in sorted(root.rglob("*.kt"))
        if not any(seg in p.parts for seg in ("test", "androidTest", "build", "build-logic"))
    ]

    for p in kt_files:
        txt = p.read_text(encoding="utf-8", errors="ignore")
        for m in dc_start.finditer(txt):
            cls = m.group(1)
            body = extract_balanced(txt, m.end() - 1)
            if "->" in body or "KFunction" in body or "KProperty" in body:
                ln = txt[: m.start()].count("\n") + 1
                func_dcs[cls] = (str(p.relative_to(root)), ln)

    violations: list[str] = []
    for cls in sorted(func_dcs):
        pat = re.compile(rf"\b{cls}\s*\(")
        for p in kt_files:
            txt = p.read_text(encoding="utf-8", errors="ignore")
            for m in pat.finditer(txt):
                args = extract_balanced(txt, m.end() - 1)
                refs = [
                    r for r in re.findall(r"[A-Za-z0-9_.)]*::[A-Za-z0-9_]+", args)
                    if not r.endswith("::class")
                ]
                if refs:
                    ln = txt[: m.start()].count("\n") + 1
                    violations.append(f"{p.relative_to(root)}:{ln} [{cls}] refs={refs}")
    return violations


def audit_apk(apk_path: Path, root: Path) -> list[tuple[str, bool, str]]:
    results: list[tuple[str, bool, str]] = []
    if not apk_path.exists():
        return [("apk-exists", False, f"APK not found: {apk_path}")]

    raw = apk_path.read_bytes()
    sha256 = hashlib.sha256(raw).hexdigest()
    results.append(("apk-info", True, f"{apk_path.name} ({len(raw) / (1024 * 1024):.2f} MB, sha256={sha256[:16]}...)"))

    # 1. zipalign -c -P 16 4
    zipalign = shutil.which("zipalign")
    if not zipalign:
        results.append(("zipalign-16kb", False, "zipalign binary not found in PATH"))
    else:
        zr = run_cmd([zipalign, "-c", "-P", "16", "4", str(apk_path)], root)
        results.append(("zipalign-16kb", zr.returncode == 0, "16 KB APK alignment OK" if zr.returncode == 0 else zr.stderr.strip() or zr.stdout.strip()))

    # 2. readelf -lW (0x4000 alignment) & readelf -d (DT_NEEDED) on every .so
    readelf = shutil.which("readelf")
    if not readelf:
        results.append(("elf-audit", False, "readelf binary not found in PATH"))
    else:
        bad_align: list[str] = []
        missing_needed: list[str] = []
        checked_sos: list[str] = []

        with zipfile.ZipFile(apk_path, "r") as zf, tempfile.TemporaryDirectory() as tmpdir:
            so_entries = [n for n in zf.namelist() if n.endswith(".so")]
            packaged_by_abi: dict[str, set[str]] = {}
            for entry in so_entries:
                parts = Path(entry).parts
                abi = parts[1] if len(parts) >= 3 and parts[0] == "lib" else "unknown"
                packaged_by_abi.setdefault(abi, set()).add(Path(entry).name)

            for entry in sorted(so_entries):
                checked_sos.append(entry)
                extracted = Path(zf.extract(entry, tmpdir))
                parts = Path(entry).parts
                abi = parts[1] if len(parts) >= 3 and parts[0] == "lib" else "unknown"

                # LOAD alignment check
                lw = run_cmd([readelf, "-lW", str(extracted)], root)
                load_aligns: list[int] = []
                for line in lw.stdout.splitlines():
                    stripped = line.strip()
                    if stripped.startswith("LOAD"):
                        tok = stripped.split()[-1]
                        try:
                            val = int(tok, 16) if tok.startswith("0x") else int(tok)
                            load_aligns.append(val)
                        except ValueError:
                            bad_align.append(f"{entry}: unparseable align '{tok}'")
                if not load_aligns or any(a < 0x4000 for a in load_aligns):
                    bad_align.append(f"{entry}: LOAD aligns={[hex(a) for a in load_aligns]} (< 0x4000)")

                # DT_NEEDED dependency check
                dy = run_cmd([readelf, "-d", str(extracted)], root)
                for line in dy.stdout.splitlines():
                    m = re.search(r"\(NEEDED\)\s+Shared library:\s+\[([^\]]+)\]", line)
                    if not m:
                        continue
                    dep = m.group(1)
                    if dep in ANDROID_SYSTEM_LIBS:
                        continue
                    if dep not in packaged_by_abi.get(abi, set()):
                        missing_needed.append(f"{entry} needs non-system '{dep}' (missing from lib/{abi}/)")

        results.append((
            "elf-16kb-align",
            len(bad_align) == 0 and len(checked_sos) > 0,
            f"Checked {len(checked_sos)} .so libs — ALL >= 0x4000" if not bad_align and checked_sos else f"Alignment failures: {bad_align or 'no .so found'}",
        ))
        results.append((
            "elf-dt-needed",
            len(missing_needed) == 0,
            f"All non-system DT_NEEDED deps satisfied across {len(checked_sos)} .so libs" if not missing_needed else f"Missing DT_NEEDED deps: {missing_needed}",
        ))

    # 3. apksigner verify --verbose
    apksigner = shutil.which("apksigner")
    if not apksigner:
        results.append(("apksigner-verify", False, "apksigner binary not found in PATH"))
    else:
        sr = run_cmd([apksigner, "verify", "--verbose", str(apk_path)], root)
        results.append((
            "apksigner-verify",
            sr.returncode == 0,
            "V2/V3 signature verified" if sr.returncode == 0 else (sr.stderr.strip() or sr.stdout.strip())[:240],
        ))

    return results


def main() -> int:
    parser = argparse.ArgumentParser(description="Klick'r 5.0.0-beta01 Static & APK Release Gate")
    parser.add_argument("--root", default=".", help="Repository root path")
    parser.add_argument(
        "--mode",
        choices=("strict", "preflight"),
        default="strict",
        help="'strict' fails on any R8 :: data-class violation; 'preflight' warns on pre-S1.1 upstream violations while enforcing all locks.",
    )
    parser.add_argument("--cpp-unlocked", action="store_true", help="Allow C++/CMake edits (Phase 4 only)")
    parser.add_argument("--apk", default="", help="Optional signed APK path for 16 KB + DT_NEEDED + apksigner gate")
    args = parser.parse_args()

    root = Path(args.root).resolve()
    checks: list[tuple[str, str, str]] = []  # (name, status PASS|WARN|FAIL, detail)

    for name, fn in (
        ("agents-budget", lambda: check_agents_budget(root)),
        ("cpp-lock", lambda: check_cpp_lock(root, args.cpp_unlocked)),
        ("schema-lock", lambda: check_schema_lock(root)),
        ("app-id-lock", lambda: check_app_id_lock(root)),
        ("conscrypt-version", lambda: check_conscrypt_version(root)),
        ("secret-hygiene", lambda: check_secret_hygiene(root)),
    ):
        ok, detail = fn()
        checks.append((name, "PASS" if ok else "FAIL", detail))

    r8_violations = check_r8_callable_refs(root)
    if not r8_violations:
        checks.append(("r8-callable-ref", "PASS", "0 :: callable references passed to data classes"))
    elif args.mode == "preflight":
        checks.append((
            "r8-callable-ref",
            "WARN",
            f"Pre-S1.1 baseline ({len(r8_violations)} known upstream hits to fix in S1.1): " + "; ".join(r8_violations),
        ))
    else:
        checks.append((
            "r8-callable-ref",
            "FAIL",
            f"{len(r8_violations)} R8 :: violations: " + "; ".join(r8_violations),
        ))

    if args.apk:
        for name, ok, detail in audit_apk(Path(args.apk).resolve(), root):
            checks.append((name, "PASS" if ok else "FAIL", detail))

    print(f"=== Klick'r Static Gate (mode={args.mode}, cpp_unlocked={args.cpp_unlocked}) ===")
    failed = 0
    for name, status, detail in checks:
        print(f"[{status:4s}] {name:18s} | {detail}")
        if status == "FAIL":
            failed += 1

    if failed:
        print(f"\nRESULT: FAIL ({failed} gate(s) failed)")
        return 1
    print("\nRESULT: PASS")
    return 0


if __name__ == "__main__":
    sys.exit(main())
