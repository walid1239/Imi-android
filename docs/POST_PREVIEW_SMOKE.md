# IMI Preview post-deployment smoke checks

Run these checks only against the branch's **Preview** URL after the owner completes [OWNER_PREVIEW_GUIDE.md](./OWNER_PREVIEW_GUIDE.md). Replace `PREVIEW_URL` with the exact deployment URL shown by Vercel; do not use a guessed or Production URL.

## 1. Set the URL

In a terminal or Cloud Shell:

```bash
export PREVIEW_URL="https://REPLACE-WITH-VERIFIED-PREVIEW-URL"
```

## 2. Public health configuration

```bash
curl -sS -i "$PREVIEW_URL/api/health"
```

Expected: HTTP 200 JSON with `"status":"ok"`, `"service":"imi-web"`, `"firebase":{"configured":true,"projectId":"imi-indroid"}`. This endpoint reports the presence of public Firebase configuration only; it does **not** prove that Firebase Auth or Firestore is reachable.

The versioned alias should return the same response:

```bash
curl -sS -i "$PREVIEW_URL/api/v1/health"
```

## 3. Public pages

```bash
curl -sS -L -o /dev/null -w 'login HTTP %{http_code}\n' "$PREVIEW_URL/login"
curl -sS -L -o /dev/null -w 'academy HTTP %{http_code}\n' "$PREVIEW_URL/academy"
```

Expected: HTTP 200 after redirects for both pages. A Vercel login/protection HTML page, 401/403, 404, or 5xx is a failed smoke check; confirm Preview Deployment Protection is disabled for this Preview and that the correct project Root Directory is `web`.

## 4. Admin health remains disabled

```bash
curl -sS -i "$PREVIEW_URL/api/v1/health/admin"
```

Expected exactly:
- HTTP status: `404`
- JSON body: `{"error":"Not found."}`

Do not set `IMI_ADMIN_HEALTH=true`. The hosted environment validator rejects that flag.

## 5. Protected write route rejects missing bearer token

```bash
curl -sS -i -X POST "$PREVIEW_URL/api/v1/academy/live-sessions" \
  -H 'Content-Type: application/json' \
  --data '{}'
```

Expected: HTTP `401` with an error JSON body because no Firebase ID token was supplied. A 200/201 response is a security failure. A 404/5xx or Vercel authentication page means the Preview route is not being reached correctly and must be investigated; do not treat it as a pass.

## 6. Record results without credentials

Record:
- Exact Vercel Preview URL and deployment commit SHA.
- UTC test time.
- HTTP status and response body for `/api/health`, `/api/v1/health`, `/api/v1/health/admin`, and the protected POST.
- Final HTTP status for `/login` and `/academy`.
- Whether Firebase public configuration reports `configured: true` and project ID `imi-indroid`.

Never paste Firebase ID tokens, OIDC tokens, `IP_HASH_SECRET`, API keys, service-account keys, or credential files into GitHub issues, chat, screenshots, or test reports.

## Important limitations

Passing these smoke checks confirms only the listed Preview HTTP behavior. It does not prove Android installation/login on a physical device, actual FCM delivery, TURN connectivity, Storage uploads, Production configuration, or legal/safety readiness.
