import { handleImiPost } from "@/lib/server/imi-api";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function HEAD(): Promise<Response> {
  return new Response(null, {
    status: 204,
    headers: {
      "Cache-Control": "no-store",
    },
  });
}

export async function POST(request: Request): Promise<Response> {
  return handleImiPost(request, "createStatus");
}
