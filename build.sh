#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
cd "$ROOT_DIR"

bash "$ROOT_DIR/check_environment.sh"

GRADLE_CMD="./gradlew"
if [ ! -x "$GRADLE_CMD" ]; then
  GRADLE_CMD="gradle"
fi

GRADLE_ARGS=("--no-daemon")
TERMUX_AAPT2="/data/data/com.termux/files/usr/bin/aapt2"
if [ -x "$TERMUX_AAPT2" ]; then
  GRADLE_ARGS+=("-Pandroid.aapt2FromMavenOverride=$TERMUX_AAPT2")
fi

echo "=== Building VYBE 3.0 APK ==="
"$GRADLE_CMD" :app:assembleDebug "${GRADLE_ARGS[@]}"

RAW_APK="$ROOT_DIR/app/build/outputs/apk/debug/app-debug.apk"
if [ ! -f "$RAW_APK" ]; then
  echo "[ERROR] Build finished but APK was not found at $RAW_APK"
  exit 1
fi

mkdir -p "$ROOT_DIR/output"
cp -f "$RAW_APK" "$ROOT_DIR/output/VYBE-3.0.apk"
cp -f "$RAW_APK" "$ROOT_DIR/VYBE-3.0.apk"

echo "[OK] Created: $ROOT_DIR/VYBE-3.0.apk"
echo "[OK] Created: $ROOT_DIR/output/VYBE-3.0.apk"
ls -lh "$ROOT_DIR/VYBE-3.0.apk"

echo "=== Creating Source Archives ==="
tar --exclude='.git' \
    --exclude='.gradle' \
    --exclude='build' \
    --exclude='app/build' \
    --exclude='output' \
    --exclude='*.apk' \
    -czf "$ROOT_DIR/output/VYBE-3.0-source.tar.gz" -C "$ROOT_DIR" .
echo "[OK] Created: $ROOT_DIR/output/VYBE-3.0-source.tar.gz"
ls -lh "$ROOT_DIR/output/VYBE-3.0-source.tar.gz"

ZIP_OUT="$ROOT_DIR/output/VYBE-3.0-source.zip"
rm -f "$ZIP_OUT"
if command -v zip >/dev/null 2>&1; then
  (cd "$ROOT_DIR" && zip -rq "$ZIP_OUT" . \
    -x ".git/*" ".gradle/*" "build/*" "app/build/*" "output/*" "*.apk")
elif command -v python3 >/dev/null 2>&1; then
  python3 - "$ROOT_DIR" "$ZIP_OUT" <<'PYEOF'
import os, sys, zipfile
root = os.path.abspath(sys.argv[1])
out_zip = os.path.abspath(sys.argv[2])
excluded_dirs = {'.git', '.gradle', 'build', 'output'}
with zipfile.ZipFile(out_zip, 'w', zipfile.ZIP_DEFLATED) as zf:
    for dirpath, dirnames, filenames in os.walk(root):
        rel_dir = os.path.relpath(dirpath, root)
        dirnames[:] = [
            d for d in dirnames
            if d not in excluded_dirs and not (rel_dir == 'app' and d == 'build')
        ]
        for fname in filenames:
            if fname.endswith('.apk'):
                continue
            full_path = os.path.join(dirpath, fname)
            rel_path = os.path.relpath(full_path, root)
            zf.write(full_path, rel_path)
PYEOF
else
  echo "[WARN] Neither zip nor python3 found; skipping ZIP archive creation."
fi
if [ -f "$ZIP_OUT" ]; then
  echo "[OK] Created: $ZIP_OUT"
  ls -lh "$ZIP_OUT"
fi

SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-$HOME/android-sdk}}"
APKSIGNER="$(find "$SDK_DIR/build-tools" -name apksigner 2>/dev/null | sort -V | tail -n 1 || true)"
if [ -n "$APKSIGNER" ] && [ -x "$APKSIGNER" ]; then
  echo "=== Verifying APK Signature ==="
  "$APKSIGNER" verify --print-certs "$ROOT_DIR/VYBE-3.0.apk"
fi

if [ -x "$TERMUX_AAPT2" ]; then
  echo "=== APK Metadata ==="
  "$TERMUX_AAPT2" dump badging "$ROOT_DIR/VYBE-3.0.apk" | grep -E "package:|application-label:|native-code:" || true
fi

echo "=== VYBE 3.0 Build Complete ==="
