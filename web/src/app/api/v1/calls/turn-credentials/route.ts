import { handleCallTurnCredentials } from "@/lib/server/calls-api";
import { methodNotAllowedResponse } from "@/lib/server/calls-core.mjs";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function POST(request: Request): Promise<Response> {
  return handleCallTurnCredentials(request);
}

export async function GET(): Promise<Response> {
  return methodNotAllowedResponse("POST");
}
