import { getAuth } from "firebase-admin/auth";
import { NextResponse } from "next/server";
import { adminApp } from "@/lib/server/imi-api";
import { serverFirestore } from "@/lib/server/firebase-project";
import { buildPreparedReelUploadConfig } from "@/lib/server/reels-upload-core.mjs";
import { handleGetTurnCredentials } from "@/lib/server/imi-social-handlers";

export const runtime = "nodejs";
export const dynamic = "force-dynamic";

export async function GET(request: Request): Promise<Response> {
  if (process.env.IMI_ADMIN_HEALTH !== "true") {
    return NextResponse.json({ error: "Not found." }, { status: 404 });
  }

  const match = /^Bearer\s+(.+)$/i.exec(request.headers.get("authorization") ?? "");
  if (!match || !match[1] || match[1].length > 8192) {
    return NextResponse.json({ error: "Unauthorized." }, { status: 401 });
  }

  try {
    const app = adminApp(request);
    const decoded = await getAuth(app).verifyIdToken(match[1], true);
    if (decoded.admin !== true) {
      return NextResponse.json({ error: "Forbidden." }, { status: 403 });
    }

    const db = serverFirestore(app);
    const snapshot = await db.doc("adminHealth/probe").get();
    const firestoreReadOk = snapshot.exists && snapshot.get("status") === "ok";

    const preparedCloudinary = buildPreparedReelUploadConfig({
      uid: decoded.uid,
      reelId: "health_probe_check",
    });
    const cloudinarySignatureReady = Boolean(
      preparedCloudinary?.provider === "cloudinary" &&
      preparedCloudinary.uploadParams?.signature &&
      preparedCloudinary.uploadUrl?.startsWith("https://")
    );

    const contactsHmacSecret = (process.env.CONTACTS_HMAC_SECRET ?? "").trim();
    const contactsHmacReady = contactsHmacSecret.length >= 16;

    const turnProbe = handleGetTurnCredentials(decoded.uid);
    const turnCredentialsGenerated = Boolean(turnProbe.turnAvailable && turnProbe.relayConfigured);

    const accountDeletionEnabled = process.env.IMI_ACCOUNT_DELETION_ENABLED === "true";

    const coreOk = firestoreReadOk;
    return NextResponse.json(
      {
        status: coreOk ? "ok" : "degraded",
        service: "imi-admin-api",
        checks: {
          firebaseAdminAuth: true,
          firestoreRead: firestoreReadOk,
          cloudinarySignatureReady,
          contactsHmacReady,
          turnCredentialsGenerated,
          turnIceServerCount: turnProbe.iceServers.length,
          turnTtlSeconds: turnProbe.ttlSeconds,
          accountDeletionEnabled,
        },
        note: "Configuration and signature checks only. Live upload/delete and WebRTC relay media traversal require active integration tests.",
      },
      { status: coreOk ? 200 : 503 }
    );
  } catch {
    return NextResponse.json({ error: "Admin health check unavailable." }, { status: 503 });
  }
}
