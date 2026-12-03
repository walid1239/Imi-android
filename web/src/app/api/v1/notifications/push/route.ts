import { handleAcademyPost } from "@/lib/server/academy-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

async function resolveOperation(request: Request): Promise<"sendChatPush" | "sendAcademyPush"> {
  const clone = request.clone();
  if (!clone.body) return "sendAcademyPush";
  const reader = clone.body.getReader();
  const chunks: Uint8Array[] = [];
  let total = 0;
  try {
    while (true) {
      const { done, value } = await reader.read();
      if (done) break;
      total += value.byteLength;
      if (total > 8192) {
        await reader.cancel();
        return "sendAcademyPush";
      }
      chunks.push(value);
    }
  } catch {
    return "sendAcademyPush";
  }
  const bytes = new Uint8Array(total);
  let offset = 0;
  for (const chunk of chunks) {
    bytes.set(chunk, offset);
    offset += chunk.byteLength;
  }
  try {
    const body = JSON.parse(new TextDecoder().decode(bytes)) as Record<string, unknown>;
    return typeof body.chatId === "string" && typeof body.messageId === "string"
      ? "sendChatPush"
      : "sendAcademyPush";
  } catch {
    return "sendAcademyPush";
  }
}

export async function POST(request: Request): Promise<Response> {
  return handleAcademyPost(request, await resolveOperation(request));
}
