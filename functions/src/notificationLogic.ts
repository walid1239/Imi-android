export type MessagePreviewInput = {
  type?: unknown;
  text?: unknown;
};

const E2EE_KEY_EXCHANGE_PREFIXES = ["imi:e2ee:key:v1:", "imi:e2ee:grpkey:v1:"];
const E2EE_CIPHERTEXT_PREFIXES = ["imi:e2ee:v1:", "imi:e2ee:v2:", "imi:e2ee:grp:v1:"];

export function isE2eeKeyExchange(text: unknown): boolean {
  if (typeof text !== "string") return false;
  const trimmed = text.trim();
  return E2EE_KEY_EXCHANGE_PREFIXES.some((prefix) => trimmed.startsWith(prefix));
}

export function isE2eeEncryptedText(text: unknown): boolean {
  if (typeof text !== "string") return false;
  const trimmed = text.trim();
  return E2EE_CIPHERTEXT_PREFIXES.some((prefix) => trimmed.startsWith(prefix));
}

export function messageNotificationPreview(input: MessagePreviewInput): string {
  const text = typeof input.text === "string" ? input.text.trim() : "";
  if (isE2eeKeyExchange(text)) return "";
  if (isE2eeEncryptedText(text)) return "🔒 رسالة مشفّرة";
  if (text) return text.slice(0, 120);
  switch (input.type) {
    case "image": return "أرسل صورة";
    case "audio": return "أرسل رسالة صوتية";
    case "video": return "أرسل مقطع فيديو";
    default: return "أرسل رسالة جديدة";
  }
}
