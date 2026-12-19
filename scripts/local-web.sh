#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
export NEXT_PUBLIC_FIREBASE_API_KEY=fake-api-key
export NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN=localhost
export NEXT_PUBLIC_FIREBASE_PROJECT_ID=demo-imi-playwright
export NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET=demo-imi-playwright.firebasestorage.app
export NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID=000000000000
export NEXT_PUBLIC_FIREBASE_APP_ID=1:000000000000:web:0000000000000000000000
export NEXT_PUBLIC_FIREBASE_EMULATORS=true IMI_USE_FIREBASE_EMULATORS=true
export CONTACTS_HMAC_SECRET="$(node -e "process.stdout.write(require('node:crypto').randomBytes(32).toString('hex'))")"
export NEXT_TELEMETRY_DISABLED=1
export CLOUDINARY_API_KEY='' CLOUDINARY_API_SECRET='' CLOUDINARY_CLOUD_NAME=''
npx --yes firebase-tools@15.37.0 emulators:exec --only auth,firestore,storage \
  --project demo-imi-playwright "cd web && ./node_modules/.bin/next dev --hostname 127.0.0.1 --port 3000"
