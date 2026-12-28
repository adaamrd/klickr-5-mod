#!/usr/bin/env bash
set -euo pipefail

# Idempotent setup for Antigravity Remote Agents / fresh Ubuntu 24.04 x86_64 VMs
echo "=== [1/4] Checking base tools & JDK 21 ==="
SUDO=""
if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then
  SUDO="sudo"
fi

MISSING_PKGS=()
command -v java >/dev/null 2>&1 || MISSING_PKGS+=(openjdk-21-jdk-headless)
command -v unzip >/dev/null 2>&1 || MISSING_PKGS+=(unzip)
command -v curl >/dev/null 2>&1 || MISSING_PKGS+=(curl)
command -v python3 >/dev/null 2>&1 || MISSING_PKGS+=(python3)
command -v readelf >/dev/null 2>&1 || MISSING_PKGS+=(binutils)

if [ -d /usr/lib/jvm/java-1.21.0-openjdk-amd64 ]; then
  JAVA_HOME_DIR="/usr/lib/jvm/java-1.21.0-openjdk-amd64"
elif [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  JAVA_HOME_DIR="/usr/lib/jvm/java-21-openjdk-amd64"
else
  MISSING_PKGS+=(openjdk-21-jdk-headless)
  JAVA_HOME_DIR="/usr/lib/jvm/java-1.21.0-openjdk-amd64"
fi

if [ "${#MISSING_PKGS[@]}" -gt 0 ]; then
  if [ -n "$SUDO" ] || [ "$(id -u)" -eq 0 ]; then
    $SUDO apt-get update -qq
    $SUDO DEBIAN_FRONTEND=noninteractive apt-get install -y -qq "${MISSING_PKGS[@]}"
  else
    echo "WARN: cannot install packages without root: ${MISSING_PKGS[*]}"
  fi
fi

if [ ! -d "$JAVA_HOME_DIR" ] && [ -d /usr/lib/jvm/java-21-openjdk-amd64 ]; then
  JAVA_HOME_DIR="/usr/lib/jvm/java-21-openjdk-amd64"
fi

echo "=== [2/4] Checking Android SDK / cmdline-tools ==="
if [ -n "${ANDROID_HOME:-}" ] && [ -w "${ANDROID_HOME}" ]; then
  SDK_DIR="$ANDROID_HOME"
elif [ -d /opt/android-sdk ] && { [ -w /opt/android-sdk ] || [ -n "$SUDO" ] || [ "$(id -u)" -eq 0 ]; }; then
  SDK_DIR="/opt/android-sdk"
else
  SDK_DIR="${HOME}/android-sdk"
fi
mkdir -p "$SDK_DIR"

SDKMANAGER=""
for cand in "$SDK_DIR/cmdline-tools/latest/bin/sdkmanager" "$SDK_DIR/cmdline-tools/bin/sdkmanager"; do
  if [ -x "$cand" ]; then
    SDKMANAGER="$cand"
    break
  fi
done

if [ -z "$SDKMANAGER" ]; then
  echo "-> Installing Android cmdline-tools..."
  TMP_ZIP="/tmp/cmdline-tools-$$.zip"
  DL_URL="$(curl -fsSL https://developer.android.com/studio | grep -oE 'https://dl\.google\.com/android/repository/commandlinetools-linux-[0-9]+_latest\.zip' | head -n 1 || true)"
  DL_URL="${DL_URL:-https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip}"
  curl -fsSL "$DL_URL" -o "$TMP_ZIP"
  mkdir -p "$SDK_DIR/cmdline-tools"
  unzip -q -o "$TMP_ZIP" -d "$SDK_DIR/cmdline-tools"
  rm -rf "$SDK_DIR/cmdline-tools/latest"
  mv "$SDK_DIR/cmdline-tools/cmdline-tools" "$SDK_DIR/cmdline-tools/latest"
  rm -f "$TMP_ZIP"
  SDKMANAGER="$SDK_DIR/cmdline-tools/latest/bin/sdkmanager"
fi

echo "=== [3/4] Installing required SDK/NDK/CMake packages ==="
export JAVA_HOME="$JAVA_HOME_DIR"
export ANDROID_HOME="$SDK_DIR"
export ANDROID_SDK_ROOT="$SDK_DIR"
export JAVA_TOOL_OPTIONS="-Xlog:os+container=error"

NEED_INSTALL=()
[ -d "$SDK_DIR/platform-tools" ] || NEED_INSTALL+=("platform-tools")
[ -d "$SDK_DIR/platforms/android-37.2" ] || NEED_INSTALL+=("platforms;android-37.2")
[ -d "$SDK_DIR/build-tools/37.0.0" ] || NEED_INSTALL+=("build-tools;37.0.0")
[ -d "$SDK_DIR/ndk/28.2.13676358" ] || NEED_INSTALL+=("ndk;28.2.13676358")
[ -d "$SDK_DIR/cmake/3.22.1" ] || NEED_INSTALL+=("cmake;3.22.1")

if [ "${#NEED_INSTALL[@]}" -gt 0 ]; then
  yes | "$SDKMANAGER" --sdk_root="$SDK_DIR" --licenses >/dev/null || true
  "$SDKMANAGER" --sdk_root="$SDK_DIR" "${NEED_INSTALL[@]}"
else
  echo "-> All required SDK packages already present."
fi

echo "=== [4/4] Writing local.properties & shell profile ==="
cat <<EOF > local.properties
sdk.dir=${SDK_DIR}
ndk.dir=${SDK_DIR}/ndk/28.2.13676358
EOF

ENV_SNIPPET="export JAVA_HOME=${JAVA_HOME_DIR}
export ANDROID_HOME=${SDK_DIR}
export ANDROID_SDK_ROOT=${SDK_DIR}
export ANDROID_NDK_HOME=${SDK_DIR}/ndk/28.2.13676358
export ANDROID_NDK_ROOT=${SDK_DIR}/ndk/28.2.13676358
export JAVA_TOOL_OPTIONS=\"-Xlog:os+container=error\"
export PATH=\"\${JAVA_HOME}/bin:\${ANDROID_HOME}/cmdline-tools/latest/bin:\${ANDROID_HOME}/platform-tools:\${ANDROID_HOME}/build-tools/37.0.0:\${PATH}\""

if [ -n "$SUDO" ] || [ "$(id -u)" -eq 0 ]; then
  printf '%s\n' "$ENV_SNIPPET" | $SUDO tee /etc/profile.d/android-sdk.sh >/dev/null
  $SUDO chmod +x /etc/profile.d/android-sdk.sh
  $SUDO ln -sf "$SDK_DIR/build-tools/37.0.0/zipalign" /usr/local/bin/zipalign 2>/dev/null || true
  $SUDO ln -sf "$SDK_DIR/build-tools/37.0.0/apksigner" /usr/local/bin/apksigner 2>/dev/null || true
fi

if ! grep -q "ANDROID_NDK_HOME" "$HOME/.bashrc" 2>/dev/null; then
  printf '\n%s\n' "$ENV_SNIPPET" >> "$HOME/.bashrc"
fi

chmod +x ./gradlew 2>/dev/null || true
echo "=== DONE: Remote environment ready ==="
