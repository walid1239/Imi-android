"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.isPasswordSession = isPasswordSession;
// Authorization is based on the signed session, never on a field sent by the client.
function isPasswordSession(token) {
    return token?.firebase?.sign_in_provider === 'password' && Boolean(token.email?.trim());
}
