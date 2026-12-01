# IMI Academy and teacher API security matrix

**Scope:** the eight Preview API routes below, as implemented on `lab/ai-studio`. This is a source-level control inventory, not a penetration-test certificate or proof of deployed configuration.

## Shared enforcement

- All eight routes accept `POST` only. If an `Origin` header is present, it must match the request origin; native clients may omit it while still requiring a Firebase ID token.
- Except for TURN credentials, requests require exactly `application/json` (optionally `charset=utf-8`), a JSON object, and a maximum body of 8 KiB. `Content-Length` is checked when supplied and the body is streamed with a byte counter before full buffering.
- IP limits use HMAC-SHA-256 over a validated IPv4 `/24` or IPv6 `/64` segment, keyed by `IP_HASH_SECRET` (minimum 32 UTF-8 bytes). The trusted header order is `x-vercel-forwarded-for`, then `x-real-ip`; generic `x-forwarded-for` is ignored. The default is 120 requests per operation per minute. If no trusted IP is present (local/emulator), the IP limiter is skipped; user limits still apply.
- User limits are independent Firestore transaction-backed windows in `apiRateLimits`.

## Eight-route control matrix

| Route | Method and Origin | Authentication and authorization | Content-Type and body | IP limit | Per-user limit |
|---|---|---|---|---|---|
| `POST /api/v1/teachers/profile` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; `teacherVerified === true`; application approved | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 5/minute |
| `POST /api/v1/academy/live-sessions` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; verified teacher, approved application and complete published profile | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 5/hour |
| `POST /api/v1/academy/live-sessions/status` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; session owner or admin; owner must remain a verified teacher | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 20/minute |
| `POST /api/v1/academy/videos` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; verified teacher, approved application and complete published profile | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 5/hour |
| `POST /api/v1/academy/videos/decision` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; `admin === true` | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 60/minute |
| `POST /api/v1/academy/reactions` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; target content must be published and publicly available | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 30/minute |
| `POST /api/v1/notifications/push` | POST only; matching Origin when supplied | Revocation-checked Firebase ID token; `admin === true` | `application/json` + optional UTF-8; JSON object; 8 KiB max | 120/minute per operation | 10/minute |
| `POST /api/v1/calls/turn-credentials` | POST only; matching Origin when supplied; GET returns 405 with `Allow: POST` | Revocation-checked Firebase ID token; anonymous sign-in is rejected | **Intentional bodyless exception:** no body and no Content-Type required | 30/minute | 10/minute |

## Source locations and test evidence

| Control | Implementation |
|---|---|
| Bounded streaming and exact JSON Content-Type | `web/src/lib/server/request-security-core.mjs` (`readBoundedRequestText`, `isJsonContentType`) |
| IP segmentation and keyed HMAC | `web/src/lib/server/request-security-core.mjs` (`segmentClientIp`, `hashClientIp`) |
| Default IP limiter (120/minute) | `web/src/lib/server/imi-api.ts` (`applyIpRateLimit`) |
| Teacher profile user limit and bearer verification | `web/src/lib/server/imi-api.ts` (`limits.saveTeacherProfile`, `handleImiPost`) |
| Academy user limits and role checks | `web/src/lib/server/academy-api.ts` (`handleAcademyPost`, operation policies and operation handlers) |
| TURN bodyless exception, 30/min IP and 10/min user | `web/src/lib/server/calls-api.ts` (`handleCallTurnCredentials`) |
| Automated security primitives | `web/scripts/request-security-core.test.mjs` |
| Hosted environment secret validation | `web/scripts/check-env.mjs` and `web/scripts/check-env.test.mjs` |
| Route and contract assertions | `web/scripts/academy-contract-docs.test.mjs`, Academy route tests and Playwright Firebase Emulator tests |

The TURN route is deliberately exempt from the JSON/body checks because it accepts no request payload. It is not exempt from Origin validation, POST-only enforcement, revocation-checked bearer authentication, the non-anonymous account requirement, or either rate limit.

## Limitations

The Preview runtime must be configured with `IP_HASH_SECRET` of at least 32 UTF-8 bytes. The source intentionally skips IP limiting when neither trusted platform IP header is available, as in local emulator runs. A successful CI run validates the tests executed at that commit; it does not prove that Vercel environment variables, Google IAM bindings, or deployed Preview settings have been configured.
