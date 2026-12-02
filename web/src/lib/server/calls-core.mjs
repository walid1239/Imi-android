export function parseStartCallInput(input, callerUid) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const conversationId = typeof input.conversationId === "string" ? input.conversationId.trim() : "";
  const calleeUid = typeof input.calleeUid === "string" ? input.calleeUid.trim() : "";
  const kind = input.kind;
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(conversationId)) throw new Error("invalid-conversation");
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(calleeUid)) throw new Error("invalid-callee");
  if (calleeUid === callerUid) throw new Error("self-call");
  if (kind !== "audio" && kind !== "video") throw new Error("invalid-kind");
  return { conversationId, calleeUid, kind };
}

export function normalizeOpenRelayIceServers(payload) {
  const raw = Array.isArray(payload) ? payload : payload && typeof payload === "object" ? payload.iceServers : null;
  if (!Array.isArray(raw) || raw.length < 1 || raw.length > 12) throw new Error("invalid-ice-servers");
  const iceServers = [];
  let hasTurn = false;
  for (const server of raw) {
    if (!server || typeof server !== "object") throw new Error("invalid-ice-server");
    const rawUrls = Array.isArray(server.urls) ? server.urls : [server.urls];
    if (rawUrls.length < 1 || rawUrls.length > 8) throw new Error("invalid-ice-urls");
    const urls = rawUrls.filter(url => typeof url === "string"
      && /^(stun|stuns|turn|turns):[a-z0-9.\-\[\]:]+(?::\d+)?(?:\?transport=(udp|tcp))?$/i.test(url));
    if (urls.length !== rawUrls.length) throw new Error("invalid-ice-url");
    const hasTurnUrl = urls.some(url => /^turns?:/i.test(url));
    if (hasTurnUrl) {
      if (typeof server.username !== "string" || !server.username
        || typeof server.credential !== "string" || !server.credential) throw new Error("missing-turn-auth");
      hasTurn = true;
    }
    iceServers.push({
      urls,
      ...(typeof server.username === "string" ? { username: server.username } : {}),
      ...(typeof server.credential === "string" ? { credential: server.credential } : {})
    });
  }
  if (!hasTurn) throw new Error("turn-not-present");
  return { iceServers, turnAvailable: true };
}

export function methodNotAllowedResponse(allowedMethod) {
  return new Response(null, { status: 405, headers: { Allow: allowedMethod } });
}

export function isTurnCredentialsMethodAllowed(method) {
  return method === "POST";
}

export function isNotificationsDispatchEnabled(value) {
  return value === "true";
}


const CALL_TRANSITIONS = Object.freeze({
  ringing: new Set(["connecting", "connected", "declined", "missed", "ended", "failed"]),
  connecting: new Set(["connected", "ended", "failed"]),
  connected: new Set(["connecting", "ended", "failed"])
});

function serverCallStatus(state) {
  if (state === "connecting" || state === "connected") return "accepted";
  return state;
}

export function parseCallTransitionInput(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const callId = typeof input.callId === "string" ? input.callId.trim() : "";
  const fromState = typeof input.fromState === "string" ? input.fromState.trim().toLowerCase() : "";
  const toState = typeof input.toState === "string" ? input.toState.trim().toLowerCase() : "";
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(callId)) throw new Error("invalid-call-id");
  if (!Object.prototype.hasOwnProperty.call(CALL_TRANSITIONS, fromState) || !CALL_TRANSITIONS[fromState].has(toState)) {
    throw new Error("invalid-call-transition");
  }
  return {
    callId,
    fromState,
    toState,
    expectedStatus: serverCallStatus(fromState),
    targetStatus: serverCallStatus(toState)
  };
}

export function parseCallOfferInput(input) {
  if (!input || typeof input !== "object" || Array.isArray(input)) throw new Error("invalid-body");
  const callId = typeof input.callId === "string" ? input.callId.trim() : "";
  const sdp = typeof input.sdp === "string" ? input.sdp : "";
  const revision = input.revision;
  if (!/^[A-Za-z0-9_-]{2,128}$/.test(callId)) throw new Error("invalid-call-id");
  if (sdp.length < 1 || sdp.length > 200000 || !sdp.startsWith("v=0")) throw new Error("invalid-sdp");
  if (!Number.isSafeInteger(revision) || revision < 1 || revision > 1000000) throw new Error("invalid-revision");
  return { callId, sdp, revision };
}
