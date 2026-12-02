# IMI Calls and Open Relay API Contract

## Common security

- All routes require a valid, non-revoked Firebase ID token in `Authorization: Bearer ...`.
- Anonymous Firebase Auth sessions are rejected for calls.
- If an `Origin` header is present, it must match the request origin; native Android may omit it.
- Rate limits are persisted transactionally in the server-only `apiRateLimits` collection.
- Server code uses Firebase Admin SDK from Next.js route handlers. No Cloud Function is required.
- All call identity and lifecycle writes are server-only. Clients can only exchange SDP and ICE data under the call's Firestore rules.

## 1. Start a call

`POST /api/v1/calls/start`

Rate limit: 5 calls per authenticated user per minute.

Request:

```json
{
  "conversationId": "conversation-id",
  "calleeUid": "recipient-uid",
  "kind": "audio"
}
```

Validation and authorization:

- `conversationId` and `calleeUid` are 2–128 URL-safe characters; caller and callee must differ.
- `kind` is `audio` or `video`.
- Both Firebase Auth users must exist. A verified teacher cannot start a private call with a non-teacher student account.
- The conversation must exist and have exactly the caller and callee as its participants.
- Both reciprocal friend documents must exist with `status: "accepted"`.
- Either user's block document for the other rejects the call.
- The server creates both documents in one Firestore transaction.

Created `calls/{callId}` fields:

- `callerUid`, `calleeUid`, `conversationId`, `kind`
- `status: "ringing"`
- `offerRevision: 0`, `answerRevision: -1`, `iceRestartCount: 0`
- `createdAt`, `updatedAt`, `expiresAt` (45 seconds after creation)

Created `users/{calleeUid}/notifications/call_{callId}` fields:

- `type: "call"`, `senderUid`, `conversationId`, `callId`
- `preview`, `createdAt`, `readAt: null`

The route then attempts best-effort FCM delivery to the callee's own `fcmTokens`; the in-app notification remains if FCM is unavailable. It removes only tokens FCM identifies as permanently invalid.

Success (201):

```json
{
  "ok": true,
  "data": {
    "callId": "generated-id",
    "status": "ringing",
    "expiresAtMillis": 1800000000000
  }
}
```

## 2. Submit or restart a WebRTC offer

`POST /api/v1/calls/offer`

Rate limit: 20 offer updates per authenticated user per minute (plus the platform IP limit).

Request:

```json
{
  "callId": "call-id",
  "sdp": "v=0\\r\\n...",
  "revision": 2
}
```

Only the original caller may submit an offer. The server validates the call ID, SDP size and positive revision, then performs a Firestore transaction that accepts only calls in `ringing` or `accepted` and requires the revision to be strictly greater than the stored `offerRevision`. A new offer clears the previous answer and resets `answerRevision` to `-1`, so the callee must answer the current offer revision. Call lifecycle status remains server-owned. This endpoint supports initial offer submission and ICE-restart renegotiation without widening client Firestore write rules.

Success:

```json
{ "ok": true, "data": { "callId": "call-id", "revision": 2 } }
```

## 3. Fetch TURN credentials

`POST /api/v1/calls/turn-credentials`

Rate limit: 10 requests per authenticated user per minute.

The configured provider is Open Relay (Metered). Server-only environment variables:

- `OPENRELAY_APP_NAME`: the Metered app subdomain only, without `.metered.live`.
- `OPENRELAY_API_KEY`: the private TURN REST API key. Never expose or log it.

The route requests `https://{OPENRELAY_APP_NAME}.metered.live/api/v1/turn/credentials?apiKey=...` server-side, validates the returned `iceServers`, and returns only the ICE configuration. It does not persist or expose the API key. The provider's public documentation does not specify a credential expiry field for this endpoint, so `expiresAt` is `null` rather than an invented TTL.

If both environment variables are absent, the route returns public STUN only with `turnAvailable: false`. If only one variable is present, the route returns 503. If the provider fails or returns invalid ICE data, the route returns 503 without exposing provider credentials.

Success:

```json
{
  "ok": true,
  "data": {
    "iceServers": [
      { "urls": ["stun:stun.example.org:3478"] },
      {
        "urls": ["turn:relay.example.org:80?transport=tcp"],
        "username": "openrelay-username",
        "credential": "openrelay-credential"
      }
    ],
    "turnAvailable": true,
    "expiresAt": null
  }
}
```

## 4. Firestore call and candidate documents

`calls/{callId}` remains server-created and server-lifecycle-managed. Participants may read it. The existing participant-scoped SDP offer/answer rules remain unchanged.

The unified ICE path is:

`calls/{callId}/candidates/{candidateId}`

Candidate document fields:

- `senderUid`: must equal the authenticated caller UID and be either `callerUid` or `calleeUid` on the parent call.
- `candidate`: non-empty string, maximum 4,096 characters.
- `sdpMid`: optional string, maximum 256 characters.
- `sdpMLineIndex`: optional integer from 0 to 65,535.
- `revision`: positive integer equal to the parent call's current `offerRevision` at write time. Candidates from older or future SDP revisions are rejected.

The same revision requirement applies to the directional `callerCandidates` and `calleeCandidates` subcollections used by the Android signaling client. Clients queue local candidates until the corresponding offer revision has been committed by the server, then discard received candidates whose revision is not the active SDP revision.

Only call participants can read candidates. A participant can create only their own candidate while the call is `ringing` or `accepted`. Candidate update and delete are denied. The legacy `callerCandidates` and `calleeCandidates` paths remain for compatibility; new clients should use `candidates`.

## 5. Provider requirements checked against official documentation

### Open Relay / Metered

- Open Relay provides 20 GB of free TURN usage each month and requires a free account plus API key for the TURN REST API.
- The official Metered Realtime free-tier page explicitly says **no credit card**, with 100 peak concurrent connections, 100,000 messages/month, and Open Relay TURN included up to 20 GB/month. The Open Relay account page itself says to sign up for a free account and does not state a card requirement.
- If the Open Relay dashboard asks for a payment card or a paid upgrade, stop; do not proceed.
- The app uses Open Relay only; it does not use the paid Metered premium TURN product.

Official pages:
- https://www.metered.ca/tools/openrelay/
- https://www.metered.ca/tools/openrelay/webrtc-signaling-server/

### Cloudflare Realtime TURN (not selected)

- Cloudflare's TURN key API requires a Cloudflare API token with the `Calls Write` permission; credential generation requires the TURN key ID and API token.
- Cloudflare documents 1,000 GB/month free, then $0.05 per GB of outbound data. Its FAQ describes self-serve TURN plans as “pay with your credit card”, and Cloudflare's billing guide requires a primary payment method to purchase paid products. Therefore Cloudflare self-serve TURN is treated as card/payment-method dependent and is **not enabled**.
- No Cloudflare account, API token, TURN key, or billing profile was created for this project.

Official pages:
- https://developers.cloudflare.com/realtime/turn/
- https://developers.cloudflare.com/realtime/turn/generate-credentials/
- https://developers.cloudflare.com/realtime/turn/faq/
- https://developers.cloudflare.com/api/resources/calls/subresources/turn/methods/create/
- https://developers.cloudflare.com/billing/get-started/create-billing-profile/

**Decision:** Cloudflare self-serve TURN is stopped because its self-serve plan is card/payment-method dependent. Continue only with Open Relay's no-card free tier (20 GB/month). Do not configure Cloudflare Realtime TURN or Metered premium TURN. If the Open Relay account flow later asks for a payment card or paid upgrade, stop and leave TURN unconfigured.
