import { createHash } from "node:crypto";
import { isIP } from "node:net";

export function isJsonContentType(value) {
  if (typeof value !== "string") return false;
  const [mediaType, ...parameters] = value.split(";");
  if (mediaType.trim().toLowerCase() !== "application/json") return false;
  return parameters.length === 0 || (parameters.length === 1 && /^\\s*charset\\s*=\\s*(?:"utf-8"|utf-8)\\s*$/i.test(parameters[0]));
}

export async function readBoundedRequestText(request, maxBytes) {
  if (!Number.isSafeInteger(maxBytes) || maxBytes < 0) throw new TypeError("Invalid body limit.");
  const declaredLength = request.headers.get("content-length");
  if (declaredLength !== null && /^\\d+$/.test(declaredLength) && Number(declaredLength) > maxBytes) {
    throw new Error("BODY_TOO_LARGE");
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
  let value = ip.toLowerCase().split("%")[0];
  if (value.includes(".")) {
    const separator = value.lastIndexOf(":");
    const ipv4 = value.slice(separator + 1).split(".").map(Number);
    if (ipv4.length !== 4 || ipv4.some(part => !Number.isInteger(part) || part < 0 || part > 255)) return null;
    value = `${value.slice(0, separator + 1)}${((ipv4[0] << 8) | ipv4[1]).toString(16)}:${((ipv4[2] << 8) | ipv4[3]).toString(16)}`;
  }
  const halves = value.split("::");
  if (halves.length > 2) return null;
  const left = halves[0] ? halves[0].split(":") : [];
  const right = halves.length === 2 && halves[1] ? halves[1].split(":") : [];
  const missing = 8 - left.length - right.length;
  if ((halves.length === 1 && missing !== 0) || (halves.length === 2 && missing < 1)) return null;
  const groups = [...left, ...Array(missing).fill("0"), ...right];
  if (groups.length !== 8 || groups.some(group => !/^[a-f0-9]{1,4}$/.test(group))) return null;
  return groups.map(group => group.padStart(4, "0"));
}

export function segmentClientIp(ip) {
  if (typeof ip !== "string") return null;
  const normalized = ip.trim().replace(/^\\[|\\]$/g, "");
  const version = isIP(normalized);
  if (version === 4) {
    const parts = normalized.split(".");
    return `${parts[0]}.${parts[1]}.${parts[2]}.0/24`;
  }
  if (version === 6) {
    const groups = ipv6Groups(normalized);
    if (!groups) return null;
    // IPv4-mapped IPv6 addresses use the same /24 grouping as native IPv4.
    if (groups.slice(0, 5).join(":") === "0000:0000:0000:0000:0000"
      && groups[5] === "ffff") {
      const a = parseInt(groups[6].slice(0, 2), 16);
      const b = parseInt(groups[6].slice(2), 16);
      const c = parseInt(groups[7].slice(0, 2), 16);
      return `${a}.${b}.${c}.0/24`;
    }
    return `${groups.slice(0, 4).join(":")}:0000:0000:0000:0000/64`;
  }
  return null;
}

export function hashClientIp(headers) {
  const candidates = [
    headers.get("x-real-ip"),
    headers.get("x-vercel-forwarded-for")?.split(",")[0],
    headers.get("x-forwarded-for")?.split(",")[0]
  ];
  for (const candidate of candidates) {
    const segment = segmentClientIp(candidate ?? "");
    if (segment) return createHash("sha256").update(`imi-ip-v1:${segment}`).digest("hex");
  }
  return null;
}
