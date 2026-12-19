"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.mergeTeacherClaims = mergeTeacherClaims;
exports.teacherClaimsMatch = teacherClaimsMatch;
exports.applyTeacherClaimsOutboxOperation = applyTeacherClaimsOutboxOperation;
function mergeTeacherClaims(existing, desiredTeacher) {
    const claims = { ...(existing ?? {}) };
    if (desiredTeacher) {
        claims.teacher = true;
        claims.teacherVerified = true;
    }
    else {
        delete claims.teacher;
        delete claims.teacherVerified;
    }
    return claims;
}
function teacherClaimsMatch(existing, desiredTeacher) {
    return desiredTeacher
        ? existing?.teacher === true && existing?.teacherVerified === true
        : existing?.teacher !== true && existing?.teacherVerified !== true;
}
/** Idempotent worker: Auth writes and Firestore acknowledgement may fail independently. */
async function applyTeacherClaimsOutboxOperation(operation, dependencies) {
    try {
        const user = await dependencies.getUser(operation.targetUid);
        if (!teacherClaimsMatch(user.customClaims, operation.desiredTeacher)) {
            await dependencies.setCustomClaims(operation.targetUid, mergeTeacherClaims(user.customClaims, operation.desiredTeacher));
        }
        await dependencies.markApplied();
    }
    catch (error) {
        await dependencies.markPending(error);
        throw error;
    }
}
