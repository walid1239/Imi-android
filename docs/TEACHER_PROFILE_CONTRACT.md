# Teacher Profile API Contract

**Endpoint:** `POST /api/v1/teachers/profile`  
**Route:** `web/src/app/api/v1/teachers/profile/route.ts`  
**Handler:** `handleImiPost(request, "saveTeacherProfile")` in `web/src/lib/server/imi-api.ts`  
**Status:** implemented on `lab/ai-studio`; Preview deployment is not implied.

## Authentication and common request rules

Send a Firebase Authentication ID token, not a refresh token or UID:

```http
POST /api/v1/teachers/profile
Authorization: Bearer <Firebase ID token>
Content-Type: application/json
```

- The server verifies the ID token with revocation checking enabled and derives the UID from the verified token.
- The account must have the Firebase Auth custom claim `teacherVerified === true`.
- The matching `teacherApplications/{uid}` document must exist and have `status: "approved"`.
- If an `Origin` header is present, it must match the request origin. Native clients may omit it.
- The body must be a JSON object, no larger than 8 KiB. `Content-Type` must be exactly `application/json`, optionally with UTF-8 charset. Arrays and primitive JSON values are rejected.
- Rate limits: 5 requests per verified user per minute for `saveTeacherProfile`, plus the default IP-segment limit of 120 requests per minute. The IP key uses HMAC-SHA-256 with Preview environment variable `IP_HASH_SECRET` (minimum 32 UTF-8 bytes), over the validated IPv4 /24 or IPv6 /64 segment.
- The route accepts POST only.

## Request body

| Field | Type | Requirement |
|---|---|---|
| `bio` | string | Required; trimmed length 30–1,200 characters |
| `photoPath` | string | Required and must be exactly empty after trimming; photo upload is not available |
| `subjectIds` | string[] | Required; 1–12 unique IDs of published curriculum nodes with `type: "subject"` |
| `levelIds` | string[] | Required; 1–12 unique IDs of published curriculum nodes with `type: "level"` |
| `contentAgreement` | boolean | Must be exactly `true` |
| `childSafetyAgreement` | boolean | Must be exactly `true` |

Each curriculum ID must match `[a-z0-9][a-z0-9_-]{1,100}`. Duplicate IDs are rejected with HTTP 400; they are not silently deduplicated. Every referenced node must exist, be published, and not have `needsReview === true`.

Example:

```json
{
  "bio": "أستاذ متخصص في الرياضيات، أقدم شروحات وتمارين منظمة لمساعدة المتعلمين.",
  "photoPath": "",
  "subjectIds": ["math-primary"],
  "levelIds": ["primary"],
  "contentAgreement": true,
  "childSafetyAgreement": true
}
```

## Successful response

HTTP 200:

```json
{
  "ok": true,
  "data": {
    "profileComplete": true,
    "photoPath": ""
  }
}
```

The server writes `teacherProfiles/{uid}` with the verified UID, display name from the approved application, biography, selected subject and level IDs, empty `photoPath`, `verified: true`, badge `أستاذ موثّق`, both agreements and their acceptance records, `profileComplete: true`, `published: true`, and server `updatedAt`.

## Errors

All error responses use `{ "error": "<public message>" }`; internal exception details, tokens and Firebase response bodies are not returned.

| HTTP | Condition |
|---|---|
| 400 | Malformed/non-object JSON, invalid field, duplicate ID, invalid curriculum selection syntax |
| 401 | Missing, invalid, expired or revoked Firebase ID token |
| 403 | Origin mismatch or account lacks `teacherVerified === true` |
| 409 | Application is not approved; non-empty photoPath; either required agreement is not accepted; curriculum node is missing, unpublished, under review or wrong type |
| 413 | Request body exceeds 8 KiB |
| 415 | Content-Type is not application/json with optional UTF-8 charset |
| 429 | User or IP rate limit exceeded |
| 503 | Firebase/Admin configuration or unexpected internal service failure |

## Verification

The Playwright Firebase Emulator test signs in as a teacher whose application was approved through the admin UI, sends this request, and asserts HTTP 200 plus the exact success envelope fields `ok`, `data.profileComplete`, and `data.photoPath`. It also verifies that a rejected teacher receives HTTP 403 when attempting the profile operation. The static contract test checks this document against the route, handler, and rate-limit declarations.
