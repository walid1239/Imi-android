# IMI Academy Live, Recorded Video, Reactions and Push API Contract

**Status:** detailed implementation contract for `lab/ai-studio`. `docs/API_CONTRACT.md` is the aggregate API index; this file defines the detailed request, response, and persistence rules for the Academy live/video/reaction/push routes.

**Base URL:** the deployed Preview API base configured for IMI. Local tests use the Next.js route handlers and Firebase Emulator Suite.

**Teacher profile prerequisite:** the teacher profile is saved separately through `POST /api/v1/teachers/profile`. Its request fields, response envelope, per-user/IP rate limits and HTTP error mapping are defined in [`docs/TEACHER_PROFILE_CONTRACT.md`](./TEACHER_PROFILE_CONTRACT.md); this live/video contract does not redefine that endpoint.

## 1. Common HTTP and security contract

All endpoints below are `POST /api/v1/...`, run in the Node.js runtime, and require a Firebase Authentication ID token:

```http
Authorization: Bearer <Firebase ID token>
Content-Type: application/json
```

- Verify the ID token with Firebase Admin SDK and revocation checking enabled. Derive the caller UID only from the verified token; never accept a UID as the authenticated actor.
- If an `Origin` header is present, it must match the request origin. Native Android requests may omit `Origin`; bearer authentication remains mandatory.
- Except for `POST /api/v1/calls/turn-credentials`, require exactly `application/json` (optional `charset=utf-8` only), a JSON object (not an array or primitive), and a body no larger than 8 KiB. Check `Content-Length` and enforce the limit while streaming before buffering the body.
- Apply both per-user and per-operation IP rate limits before business work. The IP key is HMAC-SHA-256 over the validated IPv4 `/24` or IPv6 `/64` segment, keyed by Preview secret `IP_HASH_SECRET` (minimum 32 UTF-8 bytes). Vercel headers are read in this order: `x-vercel-forwarded-for`, then `x-real-ip`; generic `x-forwarded-for` is ignored. Vercel overwrites `x-forwarded-for` to prevent client spoofing; a proxy in front of Vercel can cause the proxy address to be observed unless a supported Trusted/Verified Proxy arrangement is configured. See https://vercel.com/docs/headers/request-headers.
- Rate-limit documents live in `apiRateLimits` and are server-only.
- Success envelope: `{ "ok": true, "data": { ... } }`. Error envelope: `{ "error": "..." }`.
- Admin means the verified Firebase Auth custom claim `admin === true`.
- Verified teacher means the verified Auth custom claim `teacherVerified === true`, an approved `teacherApplications/{uid}` document, and `teacherProfiles/{uid}` with `profileComplete === true`, `published === true`, `contentAgreement === true`, and `childSafetyAgreement === true`. A teacher may act only for a `subjectId` included in that profile's `subjectIds`.
- All timestamps written by the server use Firestore server timestamps. ISO-8601 strings in requests are parsed and stored as Firestore Timestamps.
- Client writes to `teacherLiveSessions`, `teacherContent`, `teacherContentReactions`, and `users/{uid}/notifications` are denied. Admin SDK route handlers own those writes.
- No Cloud Functions, Firebase Blaze-only feature, Storage upload, or media transcoding is part of this contract. Media is referenced by an HTTPS URL supplied by an authorized teacher. A scheduled/live/ended session is metadata only: this contract does not provide a live media transport or recording service.

Common HTTP statuses: 400 invalid input; 401 missing/invalid/revoked token; 403 origin/role/ownership failure; 404 missing resource; 405 wrong method; 409 invalid state transition or duplicate; 413 body too large; 415 wrong content type; 429 rate limit; 503 Firebase/Admin configuration or upstream service unavailable.

## 2. Collections and canonical document shapes

### `teacherLiveSessions/{sessionId}`

Server-owned fields:

| Field | Type | Meaning |
|---|---|---|
| `id` | string | Same as the Firestore document ID |
| `teacherUid` | string | Verified teacher UID |
| `title` | string | 4–120 characters |
| `subjectId` | string | Published subject in the teacher profile |
| `levelId`, `trackId` | string | Published curriculum parents derived from the selected subject |
| `startsAt` | Timestamp | Scheduled start |
| `status` | `scheduled | live | ended` | Session lifecycle |
| `liveEnabled` | boolean | Always `false` until a real media provider is separately integrated |
| `createdAt`, `updatedAt` | Timestamp | Server timestamps |
| `startedAt` | Timestamp, optional | Set on transition to `live` |
| `endedAt` | Timestamp, optional | Set on transition to `ended` |
| `recordedContentId` | string, optional | The generated `teacherContent` document ID |

A session is created as `scheduled`, may transition to `live`, then to `ended`. No client can write this collection.

### `teacherContent/{contentId}`

Canonical server-owned fields:

| Field | Type | Meaning |
|---|---|---|
| `id` | string | Same as the Firestore document ID |
| `ownerUid` | string | Verified teacher UID |
| `title` | string | 4–140 characters |
| `kind` | `text | video | image | pdf | embed | recorded-video` | Content kind; `recorded-video` is reserved for a session ended by the status endpoint |
| `status` | `saved | published | removed | pendingDecision` | Moderation/publication state |
| `published` | boolean | Derived; true if and only if `status === "published"` |
| `subjectId` | string | Published subject in the teacher profile |
| `levelId` | string | Published level |
| `trackId` | string | Published track |
| `unitId` | string or null | Optional published unit |
| `curriculumNodeIds` | string[] | Ordered level, track, subject, and optional unit IDs |
| `mediaPath`, `contentType`, `fileName` | null for URL-based content | Legacy upload metadata; these API routes do not upload files |
| `reviewTier` | `light` | Existing moderation tier |
| `reviewStatus` | `pending | approved | rejected` | Existing moderation compatibility field |
| `needsHumanReview` | boolean | True until an admin publishes the item |
| `body` | string, optional | Text content, maximum 20,000 characters |
| `mediaUrl` | HTTPS URL or null | Externally hosted media; no Firebase Storage upload |
| `sourceType` | `original | teacher-agreement | official | open-license | embed` | Rights/source category |
| `sourceName` | string | 1–160 characters |
| `sourceUrl` | HTTPS URL or null | Required for official/open-license/embed |
| `license` | string | 1–160 characters |
| `permissionNote` | string | 5–1,000 characters |
| `sessionId` | string, optional | Source live session for a recorded-video |
| `likeCount`, `saveCount` | non-negative integer | Server-maintained reaction counters |
| `createdAt`, `updatedAt` | Timestamp | Server timestamps |
| `reviewedAt`, `reviewedBy`, `reviewNote` | optional | Admin decision audit fields |

State and visibility rules:

| Current/legacy state | Decision or migration | Resulting state | Visibility and rule |
|---|---|---|---|
| Legacy `draft` | Normalize on read | `saved` | Private to owner and admins |
| Legacy `rejected` | Normalize on read | `removed` | Private to owner and admins; terminal |
| `saved` | Admin publishes | `published` | Publicly readable; `published === true` |
| `published` | Admin saves without publishing | `saved` | Private to owner and admins; `published === false` |
| `pendingDecision` | Admin publishes, saves, or removes | `published`, `saved`, or `removed` | Public only after publish |
| `saved` or `published` | Admin removes | `removed` | Private to owner and admins; terminal |
| `removed` | Repeated remove only | `removed` | Idempotent; no transition out |

The `saved ⇄ published` conversion is represented by the `status` field; the legacy `published` boolean is kept in sync for existing readers. Repeating the current decision is idempotent. No transition out of `removed`.

### `teacherContentReactions/{sha256(contentId + ":" + uid)}`

Server-owned fields: `contentId`, `uid`, `reaction` (`like` or `save`), `createdAt`, `updatedAt`. The document ID is the lowercase hexadecimal SHA-256 digest of the exact UTF-8 string `${contentId}:${uid}`. It is not `${contentId}__${uid}`. This deterministic ID permits at most one active reaction per user per content without exposing the UID or risking Firestore document-ID length limits. A `none` request deletes that user's reaction. Clients cannot read or write this collection directly; route responses provide counts and the caller's resulting reaction.

### `users/{uid}/fcmTokens/{tokenId}`

The Android client continues to register and remove its own FCM token directly under its user document, using the existing Firestore rules. The token document ID must equal its `token` field. There is no `/api/v1/notifications/token` endpoint.

### `users/{uid}/notifications/{notificationId}`

Created by the push route. Fields: `type: "academy"`, `title`, `body`, `data` (string map), `createdAt`, `readAt: null`, and `delivery`. When dispatch is disabled, `delivery` is `{ sent: 0, failed: 0, status: "disabled" }`. When dispatch is enabled but no tokens exist, `delivery` remains `{ sent: 0, failed: 0, status: "pending" }`. After an FCM attempt, `delivery` is updated to `{ sent, failed }` (the status field is not retained). A user may read their own notifications and update only `readAt`, per the existing rules.

## 3. Endpoints

### Calls TURN credentials

`POST /api/v1/calls/turn-credentials` returns validated ICE server configuration for the authenticated, non-anonymous caller. This is the intentional bodyless write-route exception: it requires no JSON body and no `Content-Type`. `GET` is not supported and returns HTTP 405 with `Allow: POST`. Per-user rate limit: 10/minute; IP-segment rate limit: 30/minute. The server uses `OPENRELAY_APP_NAME` and `OPENRELAY_API_KEY` only; neither value is returned to the client. If both Open Relay variables are absent, the route succeeds with Google STUN only (`turnAvailable: false`, `expiresAt: null`). If only one is set or credentials are invalid, it returns a generic service error.

### 3.1 Create a live-session record

`POST /api/v1/academy/live-sessions`

Rate limit: 5 requests per teacher per hour.

Request:

```json
{
  "title": "مراجعة الوحدة الأولى",
  "subjectId": "math-primary",
  "startsAt": "2026-12-01T18:00:00.000Z"
}
```

Validation: verified teacher; approved application; complete and published teacher profile; subject is in the teacher profile and remains published; title 4–120 characters; `startsAt` is a valid ISO-8601 date in the future and no more than 90 days ahead.

Success (201):

```json
{
  "ok": true,
  "data": {
    "sessionId": "generated-id",
    "status": "scheduled",
    "liveEnabled": false
  }
}
```

### 3.2 Change live-session status

`POST /api/v1/academy/live-sessions/status`

Rate limit: 20 requests per teacher per minute.

Request to start:

```json
{ "sessionId": "session-id", "status": "live" }
```

Request to end (recording URL is optional and must be HTTPS when supplied):

```json
{
  "sessionId": "session-id",
  "status": "ended",
  "recordingUrl": "https://media.example.org/recordings/session-id.mp4"
}
```

Only the session owner or an admin may change status. Valid transitions are `scheduled → live` and `live → ended`. On `ended`, one Firestore transaction MUST update the session and create exactly one `teacherContent` document with `kind: "recorded-video"`, `status: "pendingDecision"`, `published: false`, the same `ownerUid`, `title`, `subjectId`, `sessionId`, optional `mediaUrl`, and server timestamps. The transaction stores the generated content ID in `teacherLiveSessions.recordedContentId`; retries must not create a second content document.

Success:

```json
{
  "ok": true,
  "data": {
    "sessionId": "session-id",
    "status": "ended",
    "recordedContentId": "generated-content-id"
  }
}
```

A `live` response returns `recordedContentId: null`. No live stream or recording is implied by this metadata operation.

### 3.3 Save teacher video/content metadata

`POST /api/v1/academy/videos`

Rate limit: 5 requests per verified teacher per hour.

Request:

```json
{
  "title": "شرح الكسور",
  "kind": "video",
  "subjectId": "math-primary",
  "levelId": "primary",
  "trackId": "general",
  "unitId": null,
  "body": "",
  "mediaUrl": "https://media.example.org/lesson.mp4",
  "sourceType": "original",
  "sourceName": "محتوى أصلي من الأستاذ",
  "sourceUrl": "",
  "license": "محتوى أصلي",
  "permissionNote": "أؤكد امتلاك الحقوق وأطلب مراجعة بشرية قبل النشر."
}
```

Validation: same verified-teacher/profile/subject requirements as session creation; title 4–140; kind is `text`, `video`, `image`, `pdf`, or `embed` (the reserved `recorded-video` kind is created only by ending a session); text kind requires `body` (50–20,000 characters); non-text kinds require an HTTPS `mediaUrl`; embed URLs must use an approved YouTube host; level/track/optional unit must be published and form a valid curriculum parent chain; source metadata follows the source validation rules above. This route stores metadata only and never uploads bytes.

Success (201):

```json
{
  "ok": true,
  "data": {
    "contentId": "generated-id",
    "status": "saved",
    "published": false
  }
}
```

### 3.4 Admin moderation/publication decision

`POST /api/v1/academy/videos/decision`

Rate limit: 60 requests per admin per minute.

Request:

```json
{
  "contentId": "content-id",
  "decision": "publish",
  "note": "تم التحقق من المصدر والحقوق."
}
```

`decision` is `publish`, `save`, or `remove`; `note` is optional and truncated to 500 characters. Requires `admin === true`. The endpoint applies only the state transitions listed above, synchronizes `published`, writes `reviewedBy`/`reviewedAt`/`reviewNote`, and appends a server-only `moderationAudit` entry.

Success:

```json
{
  "ok": true,
  "data": {
    "contentId": "content-id",
    "status": "published",
    "published": true
  }
}
```

### 3.5 Set or remove one reaction

`POST /api/v1/academy/reactions`

Rate limit: 30 requests per authenticated user per minute.

Request:

```json
{ "contentId": "content-id", "reaction": "like" }
```

`reaction` is `like`, `save`, or `none`. Content must exist and be published. A deterministic transaction on `teacherContentReactions/{sha256(contentId + ":" + uid)}` changes at most one reaction per user and adjusts `likeCount`/`saveCount` without going below zero. `none` removes the active reaction. A user cannot react to saved, pending, or removed content.

Success:

```json
{
  "ok": true,
  "data": {
    "contentId": "content-id",
    "reaction": "like",
    "likeCount": 12,
    "saveCount": 3
  }
}
```

For removal, response `reaction` is `none`.

### 3.6 Send an Academy push notification

`POST /api/v1/notifications/push`

Rate limit: 10 requests per admin per minute.

Request:

```json
{
  "targetUid": "recipient-uid",
  "title": "موعد أكاديمي جديد",
  "body": "تمت إضافة موعد مراجعة جديد.",
  "data": { "type": "academy", "sessionId": "session-id" }
}
```

Requires `admin === true`; the target user must exist. `title` is 1–80 characters; `body` is 1–240 characters; `data` is an optional string-to-string map with at most 10 entries and each value at most 500 characters. The server reads only `users/{targetUid}/fcmTokens`, creates a private notification under `users/{targetUid}/notifications`, and sends using Firebase Admin SDK Messaging. Send tokens in batches of at most 500. Remove only tokens that FCM identifies as permanently invalid/unregistered. Never log token values or message payloads.

Success:

```json
{
  "ok": true,
  "data": {
    "notificationId": "generated-id",
    "targetUid": "recipient-uid",
    "sent": 2,
    "failed": 0
  }
}
```

If `NOTIFICATIONS_DISPATCH_ENABLED` is not exactly `true`, persist the in-app notification with `delivery.status="disabled"` and return `sent: 0`, `failed: 0`, and `pushDispatch="disabled"`. If dispatch is enabled but the target has no tokens, persist the in-app notification with `delivery.status="pending"` and return `sent: 0, failed: 0` without `pushDispatch`. When tokens are sent, return the FCM `sent` and `failed` counts; the stored delivery map then contains those counts.

**IAM prerequisite:** the runtime service account needs `cloudmessaging.messages.create` on the target Firebase project and the OAuth scope `https://www.googleapis.com/auth/firebase.messaging` (or `cloud-platform`). The required permission is documented at https://firebase.google.com/docs/projects/iam/permissions/ and https://docs.cloud.google.com/iam/docs/roles-permissions/firebasecloudmessaging. The exact send permission is `cloudmessaging.messages.create`. Prefer a custom IAM role containing only this permission (plus any separately required project-read permission confirmed by runtime testing). The predefined `roles/firebasecloudmessaging.admin` role is a broader alternative and grants `cloudmessaging.*`; it is not least-privilege. The permission list is at https://docs.cloud.google.com/iam/docs/roles-permissions/firebasecloudmessaging and the HTTP v1 send method is at https://firebase.google.com/docs/reference/fcm/rest/v1/projects.messages/send. Do not assume the account already has it; do not grant a service-agent role to an ordinary service account. The Firebase Cloud Messaging API must be enabled. If the required permission/API is unavailable, the route must return a generic 503 and must not claim delivery. No service-account key is added to Git or exposed to clients.

## 4. Firestore rules requirements

- `teacherLiveSessions`: signed-in users may read only documents whose status is `scheduled`, `live`, or `ended`; owner/admin may read their private records. Client create/update/delete remain denied.
- `teacherContent`: public reads only when `status == "published"` (and the synchronized legacy `published == true`); owner/admin may also read `saved`, `pendingDecision`, and `removed`. All client writes remain denied.
- `teacherContentReactions`: deny client read/write; the API uses Admin SDK.
- `users/{uid}/fcmTokens/{tokenId}`: preserve current owner-managed token rules; no token route.
- `users/{uid}/notifications/{notificationId}`: preserve owner read and readAt-only update; creation remains server-only.
- Default deny remains in force.

## 5. Acceptance tests

Every route requires automated acceptance tests for:
1. missing, malformed, expired, or revoked bearer token → 401;
2. mismatched browser Origin → 403; native request without Origin succeeds when otherwise authorized;
3. malformed JSON, non-object body, wrong content type, and oversized body → 400/415/413;
4. rate limit exhaustion → 429;
5. wrong role, unverified teacher, unapproved application, incomplete/unpublished profile, or subject outside the profile → 403;
6. missing resource → 404; invalid lifecycle transition or duplicate create → 409;
7. successful authorized request writes the exact collection fields and returns the exact response shape;
8. transaction retry on session end does not create duplicate `teacherContent`;
9. reaction create/change/remove maintains one reaction per user and correct non-negative counters;
10. FCM sends use only the target user's token documents; no-token and invalid-token cases are covered without leaking tokens.

Firestore Emulator tests must verify the rules in section 4 for owner, admin, other signed-in user, and unauthenticated reader/writer. Route tests must use Firebase Auth/Firestore emulators or injected fakes; never send test writes to `imi-indroid`.

## 6. Explicit exclusions

No Cloud Functions, Firebase Blaze billing upgrade, Firebase Storage media upload, live media provider, automatic recording/transcoding, public live chat, or production deployment is authorized by this contract. A live session status of `live` is not proof of an active audio/video stream.
