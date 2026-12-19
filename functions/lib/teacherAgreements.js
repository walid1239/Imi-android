"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.TEACHER_CHILD_SAFETY_AGREEMENT_VERSION = exports.TEACHER_CONTENT_RIGHTS_AGREEMENT_VERSION = void 0;
exports.createTeacherAgreementAcceptances = createTeacherAgreementAcceptances;
exports.TEACHER_CONTENT_RIGHTS_AGREEMENT_VERSION = "content-rights-2026-11-19-v1";
exports.TEACHER_CHILD_SAFETY_AGREEMENT_VERSION = "child-safety-2026-11-19-v1";
/** Builds auditable acceptance metadata; callers must supply a server timestamp. */
function createTeacherAgreementAcceptances(uid, serverTimestamp) {
    if (!/^[A-Za-z0-9_-]{2,128}$/.test(uid)) {
        throw new Error("Invalid teacher uid.");
    }
    if (serverTimestamp === null || serverTimestamp === undefined) {
        throw new Error("A server timestamp is required.");
    }
    return {
        contentRights: {
            version: exports.TEACHER_CONTENT_RIGHTS_AGREEMENT_VERSION,
            acceptedBy: uid,
            acceptedAt: serverTimestamp,
        },
        childSafety: {
            version: exports.TEACHER_CHILD_SAFETY_AGREEMENT_VERSION,
            acceptedBy: uid,
            acceptedAt: serverTimestamp,
        },
    };
}
