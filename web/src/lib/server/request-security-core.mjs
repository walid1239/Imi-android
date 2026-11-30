import { createHash } from "node:crypto";
import { isIP } from "node:net";

export function isJsonContentType(value) {
  if (typeof value !== "string") return false;
  const [mediaType, ...parameters] = value.split(";");
  if (mediaType.trim().toLowerCase() !== "application/json") return false;
  return parameters.length === 0 || (parameters.length === 1 && /^\s*charset\s*=\s*(?:"utf-8"|utf-8)\s*$/i.test(parameters[0]));
}

export async function readBoundedRequestText(request, maxBytes) {
  if (!Number.isSafeInteger(maxBytes) || maxBytes < 0) throw new TypeError("Invalid body limit.");
  const declaredLength = request.headers.get("content-length");
  if (declaredLength !== null && /^\d+$/.test(declaredLength) && Number(declaredLength) > maxBytes) {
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

export function hashClientIp(headers) {
  const candidates = [
    headers.get("x-real-ip"),
    headers.get("x-vercel-forwarded-for")?.split(",")[0],
    headers.get("x-forwarded-for")?.split(",")[0]
  ];
  for (const candidate of candidates) {
    const ip = (candidate ?? "").trim().replace(/^\[|\]$/g, "");
    if (ip && isIP(ip) !== 0) {
      return createHash("sha256").update(`imi-ip-v1:${ip}`).digest("hex");
    }
  }
  return null;
}
