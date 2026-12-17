#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

PROJECT_ID="imi-indroid"
DATABASE_ID="(default)"
SKIP_TESTS=false
WITH_STORAGE=false
ONLY_INDEXES=false

for arg in "$@"; do
  case "$arg" in
    --skip-tests) SKIP_TESTS=true ;;
    --with-storage) WITH_STORAGE=true ;;
    --only-indexes) ONLY_INDEXES=true ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Usage: $0 [--skip-tests] [--only-indexes] [--with-storage]" >&2
      exit 1
      ;;
  esac
done

python3 - "$ROOT_DIR/firebase.json" "$DATABASE_ID" <<'PYEOF'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as f:
    cfg = json.load(f)
fs = cfg.get("firestore")
if isinstance(fs, list):
    fs = fs[0] if fs else {}
actual = (fs or {}).get("database", "(default)")
if actual != sys.argv[2]:
    raise SystemExit(f"ERROR: firebase.json firestore.database is '{actual}', expected '{sys.argv[2]}'.")
print(f"Verified firebase.json target database: {actual}")
PYEOF

if [[ "$SKIP_TESTS" != "true" ]]; then
  echo "==> Running Firebase Emulator security tests (Firestore rules & functions)..."
  npm run emulators:test
fi

echo "==> Checking Firebase CLI authentication for project '$PROJECT_ID'..."
if ! npx --yes firebase-tools@15.37.0 projects:list >/dev/null 2>&1; then
  echo "ERROR: Firebase CLI is not authenticated." >&2
  echo "From Android phone / Google Cloud Shell run: npx --yes firebase-tools@15.37.0 login --no-localhost" >&2
  exit 1
fi

if [[ "$ONLY_INDEXES" == "true" ]]; then
  DEPLOY_TARGETS="firestore:indexes"
else
  DEPLOY_TARGETS="firestore:rules,firestore:indexes"
fi
if [[ "$WITH_STORAGE" == "true" ]]; then
  DEPLOY_TARGETS="${DEPLOY_TARGETS},storage"
fi

echo "==> Deploying $DEPLOY_TARGETS to '$PROJECT_ID' (DB: $DATABASE_ID, Spark plan only; functions untouched)..."
npx --yes firebase-tools@15.37.0 use "$PROJECT_ID" --project "$PROJECT_ID"
npx --yes firebase-tools@15.37.0 deploy --project "$PROJECT_ID" --only "$DEPLOY_TARGETS"

echo "DONE: Deployed ($DEPLOY_TARGETS) to Firebase project '$PROJECT_ID' (DB: $DATABASE_ID)."
