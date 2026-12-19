"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.authenticateBearer = authenticateBearer;
exports.publicErrorMessage = publicErrorMessage;
const session_1 = require("./session");
const serverCore_1 = require("./serverCore");
async function authenticateBearer(authorization, verifier) {
    if (!authorization || !authorization.startsWith("Bearer ")) {
        throw new serverCore_1.CoreError("unauthenticated", "يجب تسجيل الدخول أولاً.");
    }
    const token = authorization.slice(7).trim();
    if (!token || token.length > 8192 || /\s/.test(token)) {
        throw new serverCore_1.CoreError("unauthenticated", "بيانات المصادقة غير صالحة.");
    }
    try {
        const decoded = await verifier.verifyIdToken(token);
        if (!decoded.uid || typeof decoded.uid !== "string" || !(0, session_1.isPasswordSession)(decoded)) {
            throw new Error("Invalid subject");
        }
        return decoded.uid;
    }
    catch {
        // Never forward verifier errors, token fragments, credentials, or project details.
        throw new serverCore_1.CoreError("unauthenticated", "جلسة الدخول غير صالحة أو منتهية.");
    }
}
function publicErrorMessage(error) {
    if (error instanceof serverCore_1.CoreError) {
        const status = {
            unauthenticated: 401, "invalid-argument": 400, "resource-exhausted": 429,
            "permission-denied": 403, "not-found": 404, "already-exists": 409,
            "failed-precondition": 409,
        };
        return { status: status[error.code] ?? 400, message: error.message };
    }
    return { status: 500, message: "حدث خطأ داخلي. حاول لاحقاً." };
}
