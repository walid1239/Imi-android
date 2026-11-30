import { handleCallStart } from "@/lib/server/calls-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request): Promise<Response> {
  return handleCallStart(request);
}
