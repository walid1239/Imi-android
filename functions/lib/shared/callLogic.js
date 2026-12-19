"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.terminalCallResponse = terminalCallResponse;
function terminalCallResponse(status) {
    if (status === "accepted" || status === "rejected" || status === "ended" || status === "missed") {
        return { status };
    }
    return null;
}
