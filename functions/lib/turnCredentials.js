"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.resolveIceUid = resolveIceUid;
exports.nextRateLimitState = nextRateLimitState;
exports.createIceServerConfiguration = createIceServerConfiguration;
exports.nextIceRestartCount = nextIceRestartCount;
const node_crypto_1 = require("node:crypto");
function resolveIceUid(auth, allowAnonymous) {
    const uid = auth?.uid?.trim();
    if (!uid)
        return null;
    const provider = auth?.token?.firebase?.sign_in_provider;
    if (provider === "anonymous" && !allowAnonymous)
        return null;
    return uid;
}
function nextRateLimitState(windowStartedAtMs, count, nowMs, limit, windowMs = 60_000) {
    if (!Number.isFinite(limit) || limit < 1) {
        return { allowed: false, windowStartedAtMs: nowMs, count: 0 };
    }
    if (!Number.isFinite(windowStartedAtMs) ||
        nowMs < windowStartedAtMs ||
        nowMs - windowStartedAtMs >= windowMs) {
        return { allowed: true, windowStartedAtMs: nowMs, count: 1 };
    }
    const currentCount = Number.isFinite(count) && count >= 0 ? count : 0;
    if (currentCount >= limit) {
        return { allowed: false, windowStartedAtMs: windowStartedAtMs, count: currentCount };
    }
    return { allowed: true, windowStartedAtMs: windowStartedAtMs, count: currentCount + 1 };
}
function parseStunUrls(value) {
    const urls = (value ?? "stun:stun.l.google.com:19302")
        .split(",")
        .map((url) => url.trim())
        .filter((url) => /^stuns?:[a-z0-9.\-\[\]:]+(?::\d+)?$/i.test(url));
    return urls.length ? urls : ["stun:stun.l.google.com:19302"];
}
function createIceServerConfiguration(uid, sharedSecret, hostValue, portValue, stunUrlsValue, nowMillis = Date.now(), ttlSecondsValue = 3600) {
    const stunServers = [{ urls: parseStunUrls(stunUrlsValue) }];
    const host = (hostValue ?? "").trim();
    const port = Number(portValue ?? "3478");
    if (!uid ||
        !sharedSecret ||
        !host ||
        !/^[a-z0-9.-]+$/i.test(host) ||
        host.startsWith(".") ||
        host.endsWith(".") ||
        !Number.isInteger(port) ||
        port < 1 ||
        port > 65535) {
        return { configured: false, iceServers: stunServers, expiresAt: null };
    }
    const ttlSeconds = Number.isFinite(ttlSecondsValue)
        ? Math.min(Math.max(Math.floor(ttlSecondsValue), 300), 3600)
        : 3600;
    const expiresAt = Math.floor(nowMillis / 1000) + ttlSeconds;
    const username = `${expiresAt}:${uid}`;
    const credential = (0, node_crypto_1.createHmac)("sha1", sharedSecret).update(username).digest("base64");
    return {
        configured: true,
        iceServers: [
            ...stunServers,
            {
                urls: [
                    `turn:${host}:${port}?transport=udp`,
                    `turn:${host}:${port}?transport=tcp`,
                ],
                username,
                credential,
            },
        ],
        expiresAt,
    };
}
function nextIceRestartCount(current, maximum = 2) {
    if (!Number.isInteger(current) || current < 0 || !Number.isInteger(maximum) || maximum < 1 || current >= maximum) {
        return null;
    }
    return current + 1;
}
