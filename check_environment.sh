#!/usr/bin/env bash
set -euo pipefail

echo "=== VYBE Environment Check ==="

# 1. Java 21
if ! command -v java >/dev/null 2>&1; then
  echo "[ERROR] Java not found in PATH."
  exit 1
fi
JAVA_VER=$(java -version 2>&1 | head -n 1)
echo "[OK] Java: $JAVA_VER"

# 2. Android SDK
SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/android-sdk}}"
if [ ! -d "$SDK_DIR" ]; then
  echo "[ERROR] Android SDK directory not found at: $SDK_DIR"
  exit 1
fi
echo "[OK] Android SDK: $SDK_DIR"

# 3. Android Platform (android-36 or android-35)
if [ -d "$SDK_DIR/platforms/android-36" ]; then
  echo "[OK] Platform: android-36"
elif [ -d "$SDK_DIR/platforms/android-35" ]; then
  echo "[OK] Platform: android-35"
else
  echo "[WARN] Neither android-36 nor android-35 found under $SDK_DIR/platforms"
fi

# 4. Build Tools
if [ -d "$SDK_DIR/build-tools/35.0.0" ]; then
  echo "[OK] Build Tools: 35.0.0"
elif [ -d "$SDK_DIR/build-tools" ] && [ -n "$(ls -A "$SDK_DIR/build-tools" 2>/dev/null)" ]; then
  LATEST_BT=$(ls -1 "$SDK_DIR/build-tools" | sort -V | tail -n 1)
  echo "[OK] Build Tools: $LATEST_BT"
else
  echo "[ERROR] No Android build-tools found in $SDK_DIR/build-tools"
  exit 1
fi

# 5. AAPT2
TERMUX_AAPT2="/data/data/com.termux/files/usr/bin/aapt2"
if [ -x "$TERMUX_AAPT2" ]; then
  echo "[OK] Termux AAPT2: $TERMUX_AAPT2"
elif command -v aapt2 >/dev/null 2>&1; then
  echo "[OK] AAPT2: $(command -v aapt2)"
else
  echo "[INFO] Using Gradle-managed AAPT2"
fi

# 6. Gradle
if [ -x "./gradlew" ]; then
  echo "[OK] Gradle Wrapper: ./gradlew"
elif command -v gradle >/dev/null 2>&1; then
  echo "[OK] System Gradle: $(gradle --version | grep -E '^Gradle ' || echo 'available')"
else
  echo "[ERROR] Neither ./gradlew nor gradle found."
  exit 1
fi

echo "=== Environment Ready ==="
