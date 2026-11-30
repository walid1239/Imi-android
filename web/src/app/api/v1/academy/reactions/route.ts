import { handleAcademyPost } from "@/lib/server/academy-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request): Promise<Response> {
  return handleAcademyPost(request, "setTeacherContentReaction");
}
