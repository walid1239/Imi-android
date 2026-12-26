#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT_DIR"

CHECK_LOCAL_ENV=false
SKIP_CHECKS=false
for arg in "$@"; do
  case "$arg" in
    --check-local-env) CHECK_LOCAL_ENV=true ;;
    --skip-checks) SKIP_CHECKS=true ;;
    *)
      echo "Unknown option: $arg" >&2
      echo "Usage: $0 [--check-local-env] [--skip-checks]" >&2
      exit 1
      ;;
  esac
done

REQUIRED_VERCEL_VARS=(
  NEXT_PUBLIC_FIREBASE_API_KEY
  NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN
  NEXT_PUBLIC_FIREBASE_PROJECT_ID
  NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET
  NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID
  NEXT_PUBLIC_FIREBASE_APP_ID
  FIREBASE_PROJECT_ID
  GCP_PROJECT_NUMBER
  GCP_WORKLOAD_IDENTITY_POOL_ID
  GCP_WORKLOAD_IDENTITY_POOL_PROVIDER_ID
  FIREBASE_SERVICE_ACCOUNT_EMAIL
  CLOUDINARY_CLOUD_NAME
  CLOUDINARY_API_KEY
  CLOUDINARY_API_SECRET
)

OPTIONAL_VERCEL_VARS=(
  NEXT_PUBLIC_FIREBASE_DATABASE_ID
  FIREBASE_DATABASE_ID
  NEXT_PUBLIC_FIREBASE_VAPID_KEY
  CONTACTS_HMAC_SECRET
  TURN_URLS
  TURN_STATIC_SECRET
  TURN_USERNAME
  TURN_CREDENTIAL
)

FORBIDDEN_PROD_VARS=(
  NEXT_PUBLIC_FIREBASE_EMULATORS
  IMI_USE_FIREBASE_EMULATORS
  FIREBASE_AUTH_EMULATOR_HOST
  FIRESTORE_EMULATOR_HOST
  IMI_ADMIN_HEALTH
  FIREBASE_SERVICE_ACCOUNT_JSON
)

if [[ "$SKIP_CHECKS" != "true" ]]; then
  echo "==> Verifying Node.js web unit tests and typecheck..."
  npm --prefix web run typecheck
  npm --prefix web run test:env
  npm --prefix web run test:theme
  npm --prefix web run test:reels
  npm --prefix web run test:rate-limit

  echo "==> Running local Next.js production build verification..."
  env -u NEXT_PUBLIC_FIREBASE_EMULATORS -u IMI_USE_FIREBASE_EMULATORS -u FIREBASE_SERVICE_ACCOUNT_JSON \
    NODE_ENV=production npm --prefix web run build
fi

if [[ "$CHECK_LOCAL_ENV" == "true" ]]; then
  echo "==> Checking local environment variables against production policy..."
  for key in "${REQUIRED_VERCEL_VARS[@]}"; do
    if [[ -z "${!key:-}" ]]; then
      echo "ERROR: Missing required variable: $key" >&2
      exit 1
    fi
  done
  for key in "${FORBIDDEN_PROD_VARS[@]}"; do
    if [[ -n "${!key:-}" ]]; then
      echo "ERROR: Forbidden production variable is set: $key" >&2
      exit 1
    fi
  done
  if [[ "${IMI_ACCOUNT_DELETION_ENABLED:-false}" == "true" ]]; then
    echo "ERROR: IMI_ACCOUNT_DELETION_ENABLED=true is blocked until deletion cleanup tests pass in staging." >&2
    exit 1
  fi
  CHECK_PRODUCTION_ENV=true node web/scripts/check-env.mjs
fi

if command -v vercel >/dev/null 2>&1; then
  VERCEL_CMD=(vercel)
else
  VERCEL_CMD=(npx --yes vercel@latest)
fi

echo "==> Checking Vercel authentication..."
if ! "${VERCEL_CMD[@]}" whoami >/dev/null 2>&1; then
  echo "ERROR: Vercel CLI is not authenticated. Run 'vercel login' or set VERCEL_TOKEN." >&2
  exit 1
fi

echo "==> Checking existing Vercel projects before linking (never create duplicates)..."
PROJECTS_OUT="$("${VERCEL_CMD[@]}" project ls 2>/dev/null || true)"
printf '%s\n' "$PROJECTS_OUT"

if [[ ! -f "$ROOT_DIR/web/.vercel/project.json" ]]; then
  if printf '%s\n' "$PROJECTS_OUT" | grep -qE '(^|[[:space:]])imi-chi([[:space:]]|$)'; then
    echo "==> Linking web/ to existing Vercel project 'imi-chi'..."
    "${VERCEL_CMD[@]}" link --yes --project imi-chi --cwd web
  else
    echo "ERROR: Project 'imi-chi' was not found in your active Vercel scope." >&2
    echo "If an existing project (e.g. 'imi-preview') already holds your domain, link it explicitly:" >&2
    echo "  vercel link --project <EXISTING_PROJECT_NAME> --cwd web" >&2
    exit 1
  fi
fi

echo "==> Checking domains and Production environment variable names (values stay hidden)..."
"${VERCEL_CMD[@]}" domains ls --cwd web 2>/dev/null || true
ENV_LIST="$("${VERCEL_CMD[@]}" env ls production --cwd web 2>/dev/null || true)"
if [[ -z "$ENV_LIST" ]]; then
  echo "ERROR: Could not list Production environment variables for linked project." >&2
  exit 1
fi

MISSING_REMOTE=()
for key in "${REQUIRED_VERCEL_VARS[@]}"; do
  if ! printf '%s\n' "$ENV_LIST" | grep -qE "(^|[[:space:]])${key}([[:space:]]|$)"; then
    MISSING_REMOTE+=("$key")
  fi
done
if (( ${#MISSING_REMOTE[@]} > 0 )); then
  echo "ERROR: Missing required Vercel Production env vars:" >&2
  printf '  - %s\n' "${MISSING_REMOTE[@]}" >&2
  exit 1
fi

for key in "${FORBIDDEN_PROD_VARS[@]}"; do
  if printf '%s\n' "$ENV_LIST" | grep -qE "(^|[[:space:]])${key}([[:space:]]|$)"; then
    echo "ERROR: Forbidden variable found in Vercel Production env: $key" >&2
    exit 1
  fi
done

echo "==> Deploying web/ to Vercel Production (target: https://imi-chi.vercel.app)..."
"${VERCEL_CMD[@]}" deploy --prod --cwd web

echo "==> Verifying live Production API health..."
curl -fsS https://imi-chi.vercel.app/api/health
echo ""
echo "DONE: Web production deployment verified."
