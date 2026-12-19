"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.directConversationId = directConversationId;
const node_crypto_1 = require("node:crypto");
/** Stable, symmetric ID for a one-to-one conversation. */
function directConversationId(firstUid, secondUid) {
    if (!firstUid || !secondUid || firstUid === secondUid) {
        throw new Error("Direct conversation requires two distinct user IDs.");
    }
    const canonicalPair = [firstUid, secondUid]
        .sort()
        .map((uid) => `${uid.length}:${uid}`)
        .join("");
    return `direct_${(0, node_crypto_1.createHash)("sha256").update(canonicalPair).digest("hex")}`;
}
