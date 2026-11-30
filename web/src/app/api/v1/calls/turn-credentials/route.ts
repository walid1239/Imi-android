import { handleCallTurnCredentials } from "@/lib/server/calls-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: Request): Promise<Response> {
  return handleCallTurnCredentials(request);
}
