"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.requirePassword = requirePassword;
const https_1 = require("firebase-functions/v2/https");
const session_1 = require("./shared/session");
function requirePassword(auth) {
    if (!auth?.uid || !(0, session_1.isPasswordSession)(auth.token)) {
        throw new https_1.HttpsError('unauthenticated', 'سجّل الدخول بالبريد الإلكتروني وكلمة المرور.');
    }
}
