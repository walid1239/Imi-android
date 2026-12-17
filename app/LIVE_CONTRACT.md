# عقد واجهة البث المباشر والفيديو وتفاعلات الأكاديمية (IMI Live & Academy Contract)

هذا العقد البرمجي موجّه لوكيل ChatGPT المسؤول عن جهة الخادم (`web/` و `functions/` و `docs/API_CONTRACT.md`) لتوافق كامل مع تطبيق Android في `app/`.

---

## 1. المبادئ الهندسية والقيود
1. **مجاني 100% وبدون تكلفة إضافية:** لا استخدام لخوادم بث مدفوعة ولا Firebase Storage لتخزين مقاطع البث الطويلة. يعتمد البث على روابط YouTube Live أو الروابط المباشرة غير المدرجة (Unlisted)، ويخزن التطبيق والواجهة الرابط والبيانات الوصفية فقط.
2. **بوابة صفحة الأستاذ:** لا يُسمح بأي بث مباشر إلا إذا كان للأستاذ صفحة معتمدة مسبقاً (`teachers/{uid}`).
3. **دورة حياة الجلسة:**
   - `scheduled` (مجدول) -> `live` (مباشر الآن) -> `ended` (منتهٍ).
   - عند الانتهاء (`ended`) يتحول تلقائياً إلى فيديو مسجل بحالة `pendingDecision` (بانتظار قرار الأستاذ: "حفظ في صفحتي" أو "إزالة").
4. **توفير حصة Firestore Spark:** الاستعلامات مفهرسة ومحدودة (`limit(30)`) مع تقليل تكرار الكتابة.

---

## 2. نقاط النهاية (API Endpoints - `/api/v1/academy/*`)

### 2.1 إنشاء وتحديث صفحة الأستاذ
- **المسار:** `POST /api/v1/academy/teachers/profile`
- **الترويسات:**
  - `Authorization: Bearer <Firebase_ID_Token>`
  - `Content-Type: application/json`
- **جسم الطلب (Request Body):**
```json
{
  "displayName": "أستاذ الرياضيات رشيد",
  "bio": "مدرّس مادة الرياضيات للثانوي التأهيلي بخبرة 12 سنة",
  "subjects": ["رياضيات", "فيزياء"],
  "photoPath": "profile_media/teachers/uid_avatar.jpg"
}
```
- **الاستجابة الناجحة (HTTP 200):**
```json
{
  "ok": true,
  "data": {
    "teacherId": "USER_FIREBASE_UID",
    "status": "active",
    "updatedAt": 1740000000000
  }
}
```

---

### 2.2 إنشاء / جدولة جلسة بث مباشر
- **المسار:** `POST /api/v1/academy/live-sessions`
- **الترويسات:** `Authorization: Bearer <ID_Token>`
- **جسم الطلب (Request Body):**
```json
{
  "title": "مراجعة شاملة للامتحان الوطني - المتتاليات والدوال",
  "levelId": "bac_2",
  "subjectId": "math",
  "streamUrl": "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
  "scheduledAtMillis": 1740050000000,
  "status": "scheduled"
}
```
- **الاستجابة الناجحة (HTTP 200):**
```json
{
  "ok": true,
  "data": {
    "sessionId": "live_session_abc123",
    "status": "scheduled",
    "createdAt": 1740000000000
  }
}
```

---

### 2.3 تحديث حالة البث المباشر
- **المسار:** `POST /api/v1/academy/live-sessions/status`
- **الترويسات:** `Authorization: Bearer <ID_Token>`
- **جسم الطلب:**
```json
{
  "sessionId": "live_session_abc123",
  "status": "live"
}
```
- **الاستجابة:**
```json
{
  "ok": true,
  "data": {
    "sessionId": "live_session_abc123",
    "previousStatus": "scheduled",
    "currentStatus": "live",
    "updatedAt": 1740010000000
  }
}
```

---

### 2.4 قرار الأستاذ بعد انتهاء البث (حفظ / إزالة)
- **المسار:** `POST /api/v1/academy/videos/decision`
- **الترويسات:** `Authorization: Bearer <ID_Token>`
- **جسم الطلب:**
```json
{
  "videoId": "video_from_live_abc123",
  "decision": "save"
}
```
*ملاحظة: خيار `decision` يقبل إما `"save"` أو `"discard"`.*
- **الاستجابة:**
```json
{
  "ok": true,
  "data": {
    "videoId": "video_from_live_abc123",
    "status": "published",
    "savedToProfile": true
  }
}
```

---

### 2.5 نشر فيديو مسجل مباشرة في صفحة الأستاذ
- **المسار:** `POST /api/v1/academy/videos`
- **جسم الطلب:**
```json
{
  "title": "شرح درس النهايات والاتصال",
  "levelId": "bac_1",
  "subjectId": "math",
  "videoUrl": "https://www.youtube.com/watch?v=sample123"
}
```
- **الاستجابة:**
```json
{
  "ok": true,
  "data": {
    "videoId": "video_direct_789",
    "status": "published"
  }
}
```

---

### 2.6 تفاعلات الدروس والبث (Reactions)
- **المسار:** `POST /api/v1/academy/reactions`
- **جسم الطلب:**
```json
{
  "targetType": "live",
  "targetId": "live_session_abc123",
  "reactionType": "like"
}
```
*(أنواع التفاعلات المدعومة: `like`، `heart`، `useful`، `question`)*
- **الاستجابة:**
```json
{
  "ok": true,
  "data": {
    "targetId": "live_session_abc123",
    "reactionType": "like",
    "userReacted": true,
    "counts": {
      "like": 42,
      "heart": 18,
      "useful": 35,
      "question": 4
    }
  }
}
```

---

## 3. بنية وثائق Firestore المطابقة
- `academyTeachers/{uid}`: بيانات صفحة الأستاذ.
- `academyLiveSessions/{sessionId}`: وثيقة البث، حقولها:
  - `teacherUid`: معرّف الأستاذ
  - `title`: العنوان
  - `levelId`, `subjectId`: المستوى والمادة
  - `streamUrl`: رابط الفيديو / البث
  - `status`: `"scheduled"` | `"live"` | `"ended"`
  - `scheduledAtMillis`: توقيت الجدولة
  - `reactions`: خريطة أعداد التفاعلات `{ like: 10, heart: 5, ... }`
- `academyTeacherVideos/{videoId}`:
  - `teacherUid`: معرّف الأستاذ
  - `title`: العنوان
  - `videoUrl`: رابط الفيديو
  - `status`: `"pendingDecision"` | `"published"` | `"discarded"`
