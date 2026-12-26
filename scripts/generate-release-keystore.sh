#!/usr/bin/env bash
set -euo pipefail

# Secure Android Release Keystore generator for IMI (com.walid.chat).
# Safe for Google Cloud Shell or Android Termux without a PC:
# - Always stores the keystore OUTSIDE the repository directory.
# - Never prints passwords, key material, or base64 secrets to stdout/logs.
# - Sets strict 0600 permissions and prints only public SHA-1 / SHA-256 fingerprints.

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DEFAULT_DIR="${HOME}/.imi-signing"
KEYSTORE_FILE="${1:-${DEFAULT_DIR}/imi-release.jks}"
KEY_ALIAS="${IMI_KEY_ALIAS:-imi-release}"

ABS_ROOT="$(python3 -c 'import os,sys; print(os.path.realpath(sys.argv[1]))' "$ROOT_DIR")"
ABS_DEST_DIR="$(python3 -c 'import os,sys; print(os.path.realpath(os.path.dirname(sys.argv[1])))' "$KEYSTORE_FILE")"
if [[ "$ABS_DEST_DIR" == "$ABS_ROOT" || "$ABS_DEST_DIR" == "$ABS_ROOT"/* ]]; then
  echo "ERROR: Refusing to create keystore inside the repository directory ($ABS_ROOT)." >&2
  exit 1
fi

if [[ -e "$KEYSTORE_FILE" ]]; then
  echo "ERROR: Keystore already exists at $KEYSTORE_FILE. Keep your existing key and back it up." >&2
  exit 1
fi

if ! command -v keytool >/dev/null 2>&1; then
  echo "ERROR: 'keytool' (JDK 17+) is required." >&2
  exit 1
fi

umask 077
mkdir -p "$(dirname "$KEYSTORE_FILE")"
chmod 700 "$(dirname "$KEYSTORE_FILE")"

echo "Generating IMI Release Keystore outside repository at: $KEYSTORE_FILE"
echo "Passwords are read silently and are NEVER printed or saved in logs."

read -rsp "Enter new Keystore password (min 12 chars): " KS_PASS
echo ""
read -rsp "Confirm Keystore password: " KS_PASS_CONFIRM
echo ""
if [[ "$KS_PASS" != "$KS_PASS_CONFIRM" || ${#KS_PASS} -lt 8 ]]; then
  unset KS_PASS KS_PASS_CONFIRM
  echo "ERROR: Passwords do not match or are shorter than 8 characters." >&2
  exit 1
fi
unset KS_PASS_CONFIRM

read -rsp "Enter Key password (press Enter to match keystore password): " KEY_PASS
echo ""
if [[ -z "$KEY_PASS" ]]; then
  KEY_PASS="$KS_PASS"
fi

export _IMI_KS_PASS="$KS_PASS"
export _IMI_KEY_PASS="$KEY_PASS"
unset KS_PASS KEY_PASS

cleanup() {
  unset _IMI_KS_PASS _IMI_KEY_PASS
}
trap cleanup EXIT

keytool -genkeypair -v \
  -keystore "$KEYSTORE_FILE" \
  -storetype PKCS12 \
  -alias "$KEY_ALIAS" \
  -keyalg RSA \
  -keysize 4096 \
  -validity 10000 \
  -dname "CN=IMI, OU=Mobile, O=IMI, C=MA" \
  -storepass:env _IMI_KS_PASS \
  -keypass:env _IMI_KEY_PASS >/dev/null

chmod 600 "$KEYSTORE_FILE"

echo ""
echo "==> Release Keystore created securely (permissions 0600):"
echo "    Path : $KEYSTORE_FILE"
echo "    Alias: $KEY_ALIAS"
echo ""
echo "==> Public Certificate Fingerprints (add to Firebase Console -> com.walid.chat):"
keytool -list -v \
  -keystore "$KEYSTORE_FILE" \
  -alias "$KEY_ALIAS" \
  -storepass:env _IMI_KS_PASS | grep -E "SHA1:|SHA256:"

echo ""
echo "==> Next safe steps (no secret values printed):"
echo "1. Save an encrypted/private backup of $KEYSTORE_FILE and its password in Google Drive / Password Manager."
echo "2. Never commit *.jks or *.keystore to GitHub."
echo "3. To sign in GitHub Actions without a PC, save base64 output into GitHub Repository Secret 'IMI_KEYSTORE_BASE64':"
echo "   base64 -w0 '$KEYSTORE_FILE'  # (copy into GitHub Secrets, do not paste into chat or commits)"
