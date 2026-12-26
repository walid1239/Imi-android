#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

API_URL="${IMI_API_BASE_URL:-https://imi-chi.vercel.app}"

if [[ ! "$API_URL" =~ ^https://[^/]+$ ]]; then
  echo "ERROR: IMI_API_BASE_URL must be an HTTPS origin without trailing path (e.g. https://imi-chi.vercel.app)." >&2
  exit 1
fi

if [[ ! -f "$ROOT_DIR/app/google-services.json" ]]; then
  echo "ERROR: app/google-services.json is missing locally." >&2
  echo "Place your Firebase Android config at app/google-services.json (gitignored) before building." >&2
  exit 1
fi

python3 - "$ROOT_DIR/app/google-services.json" <<'PYEOF'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as f:
    data = json.load(f)
pid = (data.get("project_info") or {}).get("project_id", "")
pnum = str((data.get("project_info") or {}).get("project_number", ""))
pkgs = [
    ((c.get("client_info") or {}).get("android_client_info") or {}).get("package_name", "")
    for c in (data.get("client") or [])
]
if pid != "imi-indroid":
    raise SystemExit(f"ERROR: google-services.json project_id='{pid}', expected 'imi-indroid'.")
if pnum != "135769436246":
    raise SystemExit(f"ERROR: google-services.json project_number='{pnum}', expected '135769436246'.")
if "com.walid.chat" not in pkgs:
    raise SystemExit(f"ERROR: google-services.json does not contain package 'com.walid.chat' (found: {pkgs}).")
print("Verified app/google-services.json -> project_id=imi-indroid (135769436246), package=com.walid.chat")
PYEOF

REQUIRED_SIGNING_VARS=(
  IMI_KEYSTORE_PATH
  IMI_KEYSTORE_PASSWORD
  IMI_KEY_ALIAS
  IMI_KEY_PASSWORD
)

for var in "${REQUIRED_SIGNING_VARS[@]}"; do
  if [[ -z "${!var:-}" ]]; then
    echo "ERROR: Missing signing environment variable: $var" >&2
    exit 1
  fi
done

if [[ ! -f "$IMI_KEYSTORE_PATH" ]]; then
  echo "ERROR: Keystore file not found at IMI_KEYSTORE_PATH." >&2
  exit 1
fi

ABS_ROOT="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$ROOT_DIR")"
ABS_KEYSTORE="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$IMI_KEYSTORE_PATH")"
if [[ "$ABS_KEYSTORE" == "$ABS_ROOT"/* ]]; then
  echo "ERROR: Keystore must stay OUTSIDE the repository directory ($ABS_ROOT)." >&2
  exit 1
fi

echo "==> Building signed Android Release AAB & APK for $API_URL (--no-daemon --max-workers=1)..."
./gradlew --no-daemon --max-workers=1 \
  :app:bundleRelease :app:assembleRelease \
  -PIMI_API_BASE_URL="$API_URL" \
  --console=plain

AAB_PATH="$ROOT_DIR/app/build/outputs/bundle/release/app-release.aab"
APK_PATH="$ROOT_DIR/app/build/outputs/apk/release/app-release.apk"

if [[ ! -f "$AAB_PATH" || ! -f "$APK_PATH" ]]; then
  echo "ERROR: Release artifacts not found after Gradle build." >&2
  exit 1
fi

echo "==> Release Artifact Fingerprints:"
sha256sum "$AAB_PATH" "$APK_PATH"
ls -lh "$AAB_PATH" "$APK_PATH"

if command -v apksigner >/dev/null 2>&1; then
  echo "==> Verifying APK signature..."
  apksigner verify --print-certs "$APK_PATH"
fi

echo "==> Release Keystore Certificate Fingerprints (add to Firebase Console -> Project Settings -> Android App):"
keytool -list -v \
  -keystore "$IMI_KEYSTORE_PATH" \
  -alias "$IMI_KEY_ALIAS" \
  -storepass:env IMI_KEYSTORE_PASSWORD \
  | grep -E "SHA1:|SHA256:" || true
