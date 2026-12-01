# IMI Preview setup guide for the project owner

**Purpose:** configure the optional web/API Preview backend used by the Android IMI app. This is not an Android app, APK, or replacement for the Android client. The Android package remains `com.walid.chat`; Firebase remains on the Spark plan.

**Safety:** this guide does not authorize a Production deployment, Firebase Blaze upgrade, Cloud Functions deployment, PR merge, or Release publication. Do not merge PR #7 or PR #4 as part of these steps.

## 1. Phone-only preparation

1. Open Chrome on the phone and enable **Desktop site** from the browser menu.
2. Open [Vercel](https://vercel.com/) and sign in. Create/use a **Hobby** team/project only; do not choose a paid plan.
3. Open [Google Cloud Console](https://console.cloud.google.com/) in another tab and select the existing project whose ID is `imi-indroid` (project number `135769436246`).
4. Open [Cloud Shell](https://console.cloud.google.com/) using the terminal icon at the top of the console. Cloud Shell lets you paste the commands below from the phone.

**Stop condition:** if Google Cloud asks you to enable billing, upgrade to a paid account, add a payment card, or accept a billing account, stop immediately. Do not add a card or continue. Firebase Spark must remain unchanged.

## 2. Create the Vercel Preview project

1. In Vercel, choose **Add New → Project**, import the existing GitHub repository `walid1239/Imi-android`.
2. Set the project name to a value you can identify. Record its exact Vercel project name as `PROJECT_NAME`; do not assume it is `imi-preview`.
3. In **Build and Development Settings**, set **Root Directory** to `web`.
4. Enable **Include source files outside of the Root Directory**. The web server imports shared TypeScript modules from `functions/src`, so this setting is required.
5. Keep the framework as Next.js and use the repository's existing build/install commands; do not add a custom deployment command.
6. Under **Deployment Protection**, turn off Vercel Authentication for **Preview deployments only** so the Android app can reach the Preview API. Do not weaken Production protection or create a Production deployment.
7. In the Vercel team/project URL, record the exact team slug as `TEAM_SLUG`. Do not guess either value.

Vercel documents that OIDC federation is available on all plans and that the team issuer, audience, and subject identify the Vercel team, project and environment: [Vercel GCP OIDC guide](https://vercel.com/docs/oidc/gcp).

## 3. Create Google Workload Identity Federation

Use Google Cloud Shell. The commands below create a dedicated Preview identity and service account in the existing Firebase project. Replace only the two bracketed values after reading them from Vercel.

```bash
export PROJECT_ID="imi-indroid"
export PROJECT_NUMBER="135769436246"
export POOL_ID="imi-vercel-preview"
export PROVIDER_ID="vercel-preview"
export SA_ID="imi-api-runtime"
export SA_EMAIL="${SA_ID}@${PROJECT_ID}.iam.gserviceaccount.com"
export TEAM_SLUG="[TEAM_SLUG_FROM_VERCEL]"
export VERCEL_PROJECT="[PROJECT_NAME_FROM_VERCEL]"
export PREVIEW_SUBJECT="owner:${TEAM_SLUG}:project:${VERCEL_PROJECT}:environment:preview"

gcloud config set project "$PROJECT_ID"

# Enable only the identity APIs needed for federation.
gcloud services enable iam.googleapis.com sts.googleapis.com iamcredentials.googleapis.com --project="$PROJECT_ID"

# Create a pool dedicated to Vercel Preview.
gcloud iam workload-identity-pools create "$POOL_ID" \
  --project="$PROJECT_ID" --location="global" \
  --display-name="IMI Vercel Preview"

# Trust the Vercel team issuer and its default team audience.
gcloud iam workload-identity-pools providers create-oidc "$PROVIDER_ID" \
  --project="$PROJECT_ID" --location="global" \
  --workload-identity-pool="$POOL_ID" \
  --display-name="IMI Vercel Preview" \
  --issuer-uri="https://oidc.vercel.com/$TEAM_SLUG" \
  --allowed-audiences="https://vercel.com/$TEAM_SLUG" \
  --attribute-mapping="google.subject=assertion.sub" \
  --attribute-condition="assertion.sub == '$PREVIEW_SUBJECT'"

# Create the least-privilege runtime identity.
gcloud iam service-accounts create "$SA_ID" \
  --project="$PROJECT_ID" \
  --display-name="IMI Preview API runtime"

# Required for Firestore server-side reads/writes and Firebase Auth claim updates.
gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:$SA_EMAIL" \
  --role="roles/datastore.user"

gcloud projects add-iam-policy-binding "$PROJECT_ID" \
  --member="serviceAccount:$SA_EMAIL" \
  --role="roles/firebaseauth.admin"

# Allow only this Vercel project's Preview subject to impersonate the runtime SA.
gcloud iam service-accounts add-iam-policy-binding "$SA_EMAIL" \
  --project="$PROJECT_ID" \
  --role="roles/iam.workloadIdentityUser" \
  --member="principal://iam.googleapis.com/projects/$PROJECT_NUMBER/locations/global/workloadIdentityPools/$POOL_ID/subject/$PREVIEW_SUBJECT"
```

Do not grant Project Owner or Editor. Do not create or download a service-account JSON key. Do not add `FIREBASE_SERVICE_ACCOUNT_JSON`. Push notifications are disabled by default; do not grant FCM permissions or enable dispatch in this Preview setup.

If an API enablement or IAM command requests billing/card details, stop. Do not work around the prompt.

## 4. Add Preview environment variables in Vercel

In Vercel → Project → Settings → Environment Variables, add these variables with **Preview** scope only. Copy Firebase web configuration values from Firebase Console → Project settings → General → your registered Web app; do not guess the API key or Storage bucket.

| Variable | Value |
|---|---|
| `NEXT_PUBLIC_FIREBASE_API_KEY` | Copy the Web app's `apiKey` exactly |
| `NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN` | Copy the Web app's `authDomain` exactly |
| `NEXT_PUBLIC_FIREBASE_PROJECT_ID` | `imi-indroid` |
| `NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET` | Copy the Web app's `storageBucket` exactly |
| `NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID` | `135769436246` |
| `NEXT_PUBLIC_FIREBASE_APP_ID` | `1:135769436246:web:20fd4bb2d14436e6478bf7` |
| `FIREBASE_PROJECT_ID` | `imi-indroid` |
| `GCP_PROJECT_NUMBER` | `135769436246` |
| `GCP_WORKLOAD_IDENTITY_POOL_ID` | `imi-vercel-preview` |
| `GCP_WORKLOAD_IDENTITY_POOL_PROVIDER_ID` | `vercel-preview` |
| `FIREBASE_SERVICE_ACCOUNT_EMAIL` | `imi-api-runtime@imi-indroid.iam.gserviceaccount.com` |
| `IP_HASH_SECRET` | Generate a random secret locally with `openssl rand -hex 32`; paste it directly into Vercel and never into Git, chat, screenshots, or logs |

Set all 12 variables for Preview only. Do not set Production or Development values as part of this task. Do not add `IMI_ADMIN_HEALTH`, `IMI_ACCOUNT_DELETION_ENABLED`, emulator flags, or any service-account JSON key. The build's `check-env.mjs` rejects these unsafe hosted settings.

## 5. Verify the identity setup without exposing secrets

In Cloud Shell, run:

```bash
gcloud iam workload-identity-pools providers describe "$PROVIDER_ID" \
  --project="$PROJECT_ID" --location="global" \
  --workload-identity-pool="$POOL_ID" \
  --format="yaml(name,oidc.issuerUri,attributeMapping,attributeCondition)"

gcloud iam service-accounts get-iam-policy "$SA_EMAIL" \
  --project="$PROJECT_ID" --format="yaml(bindings)"

gcloud projects get-iam-policy "$PROJECT_ID" \
  --flatten="bindings[].members" \
  --filter="bindings.members:serviceAccount:$SA_EMAIL" \
  --format="table(bindings.role,bindings.members)"
```

Confirm the provider issuer is `https://oidc.vercel.com/TEAM_SLUG`, the audience is `https://vercel.com/TEAM_SLUG`, the subject mapping is `google.subject=assertion.sub`, and the subject condition is restricted to the exact Vercel Preview project. Confirm the service account has only the two runtime roles above plus its Workload Identity User binding. Do not paste secrets or tokens into a report.

## 6. Wait for the Preview build and smoke-test it

After the project settings and variables are saved, let Vercel create only the branch Preview. Do not promote it to Production. Follow [POST_PREVIEW_SMOKE.md](./POST_PREVIEW_SMOKE.md) and record the Preview URL and HTTP results. A green build alone does not prove Firebase Admin connectivity.

## 7. Explicitly out of scope

- No Firebase Blaze upgrade, billing account, or payment card.
- No Cloud Functions deployment or new Cloud Functions.
- No Firebase rules deployment.
- No Production deployment, PR merge, Android Release, or APK publication.
- No enabling real push dispatch or live media transport.
