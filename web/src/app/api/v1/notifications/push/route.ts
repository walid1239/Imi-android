import { handleAcademyPost } from "@/lib/server/academy-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request): Promise<Response> {
  const body = await request.clone().json().catch(() => null) as Record<string, unknown> | null;
  const operation = body && typeof body.chatId === "string" && typeof body.messageId === "string"
    ? "sendChatPush"
    : "sendAcademyPush";
  return handleAcademyPost(request, operation);
}
