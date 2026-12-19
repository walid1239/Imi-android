"use strict";
Object.defineProperty(exports, "__esModule", { value: true });
exports.LESSON_SOURCE_TYPES = void 0;
exports.validateLessonSource = validateLessonSource;
exports.canPublishLessonSource = canPublishLessonSource;
exports.LESSON_SOURCE_TYPES = [
    "official",
    "open-license",
    "embed",
    "original",
    "teacher-agreement",
];
function requiredText(value, field, maxLength) {
    if (typeof value !== "string")
        throw new Error(`حقل ${field} مطلوب.`);
    const normalized = value.trim();
    if (!normalized || normalized.length > maxLength)
        throw new Error(`حقل ${field} مطلوب ويجب ألا يتجاوز ${maxLength} حرفاً.`);
    return normalized;
}
function validateLessonSource(input) {
    if (typeof input.sourceType !== "string" || !exports.LESSON_SOURCE_TYPES.includes(input.sourceType)) {
        throw new Error("نوع مصدر الدرس غير صالح.");
    }
    const sourceType = input.sourceType;
    const sourceName = requiredText(input.sourceName, "اسم المصدر", 160);
    const license = requiredText(input.license, "الترخيص", 160);
    const permissionNote = requiredText(input.permissionNote, "ملاحظة الإذن", 1000);
    const rawUrl = input.sourceUrl === undefined || input.sourceUrl === null ? "" : input.sourceUrl;
    if (typeof rawUrl !== "string" || rawUrl.length > 2048)
        throw new Error("رابط المصدر غير صالح.");
    const sourceUrl = rawUrl.trim();
    if (["official", "open-license", "embed"].includes(sourceType) && !sourceUrl) {
        throw new Error("رابط المصدر مطلوب لهذا النوع.");
    }
    if (sourceUrl) {
        let parsed;
        try {
            parsed = new URL(sourceUrl);
        }
        catch {
            throw new Error("رابط المصدر غير صالح.");
        }
        if (parsed.protocol !== "https:")
            throw new Error("يجب أن يستخدم رابط المصدر HTTPS.");
    }
    if (sourceType === "original" && !/مراجعة|review/i.test(permissionNote)) {
        throw new Error("يجب توضيح أن المحتوى الأصلي يحتاج إلى مراجعة بشرية.");
    }
    if (sourceType === "teacher-agreement" && !/اتفاق|إذن|موافقة|agreement|permission/i.test(permissionNote)) {
        throw new Error("يجب توثيق الاتفاق أو الإذن مع الأستاذ.");
    }
    return {
        sourceType,
        sourceName,
        ...(sourceUrl ? { sourceUrl } : {}),
        license,
        permissionNote,
    };
}
function canPublishLessonSource(source, reviewerUid) {
    try {
        validateLessonSource(source);
        return typeof source.addedBy === "string"
            && source.addedBy.length > 0
            && reviewerUid.trim().length > 0;
    }
    catch {
        return false;
    }
}
