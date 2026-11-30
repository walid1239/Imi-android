import { createHmac } from "node:crypto";
import { isIP } from "node:net";

export function isJsonContentType(value) {
  if (typeof value !== "string") return false;
  const [mediaType, ...parameters] = value.split(";");
  if (mediaType.trim().toLowerCase() !== "application/json") return false;
  if (parameters.length === 0) return true;
  if (parameters.length !== 1) return false;
  const pair = parameters[0].trim().split("=");
  if (pair.length !== 2) return false;
  const name = pair[0].trim().toLowerCase();
  const charset = pair[1].trim().toLowerCase().replaceAll('"', "");
  return name === "charset" && charset === "utf-8";
}

export async function readBoundedRequestText(request, maxBytes) {
  if (!Number.isSafeInteger(maxBytes) || maxBytes < 0) throw new TypeError("Invalid body limit.");
  const declaredLength = request.headers.get("content-length");
  if (declaredLength !== null) {
    const value = declaredLength.trim();
    const digitsOnly = value.length > 0 && [...value].every(char => char >= "0" && char <= "9");
    if (digitsOnly && Number(value) > maxBytes) throw new Error("BODY_TOO_LARGE");
  }
  if (!request.body) return "";
  const reader = request.body.getReader();
  const decoder = new TextDecoder("utf-8", { fatal: true });
  let bytes = 0;
  let output = "";
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      bytes += value.byteLength;
      if (bytes > maxBytes) {
        try { await reader.cancel("Request body exceeds limit."); } catch { /* The limit still applies if cancellation fails. */ }
        throw new Error("BODY_TOO_LARGE");
      }
      output += decoder.decode(value, { stream: true });
    }
    output += decoder.decode();
    return output;
  } catch (error) {
    if (error instanceof Error && error.message === "BODY_TOO_LARGE") throw error;
    throw new Error("INVALID_BODY_ENCODING");
  } finally {
    reader.releaseLock();
  }
}

function ipv6Groups(ip) {
  let value = ip.toLowerCase();
  if (value.includes(".")) {
    const separator = value.lastIndexOf(":");
    const octets = value.slice(separator + 1).split(".").map(Number);
    if (octets.length !== 4) return null;
    const high = ((octets[0] << 8) | octets[1]).toString(16);
    const low = ((octets[2] << 8) | octets[3]).toString(16);
    value = value.slice(0, separator + 1) + high + ":" + low;
  }
  const halves = value.split("::");
  if (halves.length > 2) return null;
  const left = halves[0] ? halves[0].split(":") : [];
  const right = halves.length === 2 && halves[1] ? halves[1].split(":") : [];
  const missing = 8 - left.length - right.length;
  if (halves.length === 1 && missing !== 0) return null;
  if (halves.length === 2 && missing < 1) return null;
  const groups = [...left, ...Array(missing).fill("0"), ...right];
  if (groups.length !== 8) return null;
  return groups.map(group => group.padStart(4, "0"));
}

export function segmentClientIp(ip) {
  if (typeof ip !== "string") return null;
  let normalized = ip.trim();
  if (normalized.startsWith("[") && normalized.endsWith("]")) {
    normalized = normalized.slice(1, -1);
  }
  const version = isIP(normalized);
  if (version === 4) {
    const parts = normalized.split(".");
    return parts.slice(0, 3).join(".") + ".0/24";
  }
  if (version === 6) {
    const groups = ipv6Groups(normalized);
    if (!groups) return null;
    const mapped = groups.slice(0, 5).every(group => group === "0000") && groups[5] === "ffff";
    if (mapped) {
      const a = Number.parseInt(groups[6].slice(0, 2), 16);
      const b = Number.parseInt(groups[6].slice(2), 16);
      const c = Number.parseInt(groups[7].slice(0, 2), 16);
      return a + "." + b + "." + c + ".0/24";
    }
    return groups.slice(0, 4).join(":") + ":0000:0000:0000:0000/64";
  }
  return null;
}

export function hashClientIp(headers, secret) {
  // Vercel supplies these platform headers. Do not trust the generic x-forwarded-for
  // header: an external proxy can replace it unless Vercel Trusted Proxy is configured.
  const candidates = [
    headers.get("x-vercel-forwarded-for")?.split(",")[0]?.trim(),
    headers.get("x-real-ip")?.trim()
  ];
  for (const candidate of candidates) {
    const segment = segmentClientIp(candidate ?? "");
    if (segment) {
      if (typeof secret !== "string" || Buffer.byteLength(secret, "utf8") < 32) {
        throw new Error("IP_HASH_SECRET must contain at least 32 UTF-8 bytes.");
      }
      return createHmac("sha256", secret).update("imi-ip-v1:" + segment).digest("hex");
    }
  }
  return null;
}
