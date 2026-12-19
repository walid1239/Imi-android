"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.STATUS_COOLDOWN_MS = exports.STATUS_LIFETIME_MS = void 0;
exports.validateStatusInput = validateStatusInput;
exports.statusExpiryMillis = statusExpiryMillis;
exports.isStatusCooldownActive = isStatusCooldownActive;
exports.STATUS_LIFETIME_MS = 28 * 60 * 60 * 1000;
exports.STATUS_COOLDOWN_MS = 30 * 1000;
function validateStatusInput(textValue, mediaTypeValue) {
    const text = typeof textValue === "string" ? textValue.trim() : "";
    if (text.length > 700)
        throw new Error("نص الحالة يتجاوز 700 حرف.");
    const allowedMediaTypes = ["image/jpeg", "image/png", "image/webp"];
    if (mediaTypeValue !== undefined && !allowedMediaTypes.includes(mediaTypeValue)) {
        throw new Error("نوع صورة الحالة غير مدعوم.");
    }
    if (!text && mediaTypeValue === undefined)
        throw new Error("أضف نصاً أو صورة قبل النشر.");
    return {
        text,
        ...(mediaTypeValue === undefined ? {} : { mediaType: mediaTypeValue }),
    };
}
function statusExpiryMillis(createdAtMillis) {
    return createdAtMillis + exports.STATUS_LIFETIME_MS;
}
function isStatusCooldownActive(lastCreatedAtMillis, nowMillis) {
    return lastCreatedAtMillis !== undefined && nowMillis - lastCreatedAtMillis < exports.STATUS_COOLDOWN_MS;
}
