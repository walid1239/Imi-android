# مقترح عقد واجهة البرمجة وقواعد Firestore — تبويب الأكاديمية (للمراجعة والتنفيذ على الخادم)

> **حالة الملف:** مقترح تقني موجه إلى وكيل الخادم (`ChatGPT`) لأن `docs/API_CONTRACT.md` غير موجود حالياً في المستودع، كما أن مسارات `/api/v1` الخاصة بالبث المباشر والفيديوهات المسجلة والتفاعلات وقواعدها في `firestore.rules` لم تُنشأ بعد.
>
> **التزام التطبيق:** كل عمليات الكتابة الحساسة في `app/` تمر عبر `ImiApiClient` مع رمز مصادقة Firebase Bearer Token، ولا ينتحل التطبيق أي نجاح وهمي عند غياب المسار أو الخادم.

---

## 1. نقاط النهاية المقترحة (`/api/v1/academy/*`)

جميع المسارات تتطلب:
- `Authorization: Bearer <Firebase ID Token>` (مرفوض للجلسات المجهولة).
- التحقق على الخادم من هوية المستخدم المصادق (`uid`) ومن الملكية قبل أي تعديل، دون اشتراط طلب اعتماد أستاذ مسبق (ينشئ المستخدم صفحته ويبدأ العمل مباشرة).
- غلاف الاستجابة الموحد المتوافق مع `ImiApiHttp.parseResponse`:
  - عند النجاح: `HTTP 200` مع `{"ok": true, "data": { ... }}`
  - عند الخطأ: `HTTP 4xx/5xx` مع `{"ok": false, "error": "<رسالة عربية واضحة>"}`

### 1.1 إنشاء/تحديث صفحة الأستاذ (`teachers/{uid}` / `teacherProfiles/{uid}`)
- **المسار:** `POST /api/v1/academy/teachers/profile`
- **الشرط على الخادم:** أي مستخدم مصادق (غير مجهول) يمكنه إنشاء صفحته والبدء مباشرة دون طلب اعتماد مسبق.
- **الطلب:**
```json
{
  "displayName": "الأستاذ طارق العلمي",
  "photoUrl": "https://cdn.example.com/avatar.jpg",
  "coverUrl": "https://cdn.example.com/cover.jpg",
  "bio": "أستاذ الرياضيات والفيزياء للثانوي",
  "subjectIds": ["high-math", "high-physics"],
  "levelIds": ["high"],
  "headline": "أستاذ في الأكاديمية"
}
```
- **الاستجابة (`data`):**
```json
{
  "uid": "teacher_uid_123",
  "displayName": "الأستاذ طارق العلمي",
  "photoUrl": "https://cdn.example.com/avatar.jpg",
  "coverUrl": "https://cdn.example.com/cover.jpg",
  "bio": "أستاذ الرياضيات والفيزياء للثانوي",
  "subjects": ["high-math", "high-physics"],
  "headline": "أستاذ في الأكاديمية",
  "published": true
}
```

### 1.2 إنشاء بث مباشر (`liveSessions/{id}`)
- **المسار:** `POST /api/v1/academy/live-sessions`
- **الشرط على الخادم:** المستخدم **لديه صفحة منشورة** (`teacherProfiles/{uid}.published == true`).
- **الطلب:**
```json
{
  "title": "مراجعة الدوال العددية",
  "levelId": "high",
  "subjectId": "high-math",
  "subject": "الرياضيات",
  "streamUrl": "https://cdn.example.com/live/session.m3u8",
  "startsAt": 1795800000000
}
```
  - `startsAt` اختياري (`null` يعني بث جاهز أو فوري؛ الحالة الابتدائية `scheduled`).
  - `streamUrl` اختياري (إن أُدخل فيجب أن يكون رابط `https://` مباشر غير مرتبط بيوتيوب؛ أو يترك فارغاً لإنشاء غرفة بث داخل المنصة).
- **الاستجابة (`data`):**
```json
{
  "id": "live_abc123",
  "teacherUid": "teacher_uid_123",
  "teacherName": "الأستاذ طارق العلمي",
  "title": "مراجعة الدوال العددية",
  "levelId": "high",
  "subjectId": "high-math",
  "subject": "الرياضيات",
  "streamUrl": "https://cdn.example.com/live/session.m3u8",
  "status": "scheduled",
  "startsAt": 1795800000000
}
```

### 1.3 تحديث حالة البث (`scheduled` -> `live` -> `ended`)
- **المسار:** `POST /api/v1/academy/live-sessions/status`
- **الشرط على الخادم:**
  - Caller هو `teacherUid` مالك الجلسة.
  - الانتقالات المسموحة فقط: `scheduled -> live`، أو `scheduled/live -> ended`.
  - **التحويل التلقائي عند الانتهاء (`ended`):** عند التحول إلى `ended` ينشئ الخادم تلقائياً وثيقة في `teacherVideos/{videoId}` بالقيم:
    - `origin: "live"`
    - `state: "pendingDecision"`
    - `sourceUrl: liveSession.streamUrl`
    - `liveSessionId: id`
    - `teacherUid`, `title`, `levelId`, `subjectId`
- **الطلب:**
```json
{
  "sessionId": "live_abc123",
  "status": "ended"
}
```
- **الاستجابة (`data`):**
```json
{
  "id": "live_abc123",
  "teacherUid": "teacher_uid_123",
  "teacherName": "الأستاذ طارق العلمي",
  "title": "مراجعة الدوال العددية",
  "levelId": "high",
  "subjectId": "high-math",
  "subject": "الرياضيات",
  "streamUrl": "https://cdn.example.com/live/session.m3u8",
  "status": "ended",
  "startsAt": 1795800000000
}
```

### 1.4 حسم مصير الفيديو المسجل من البث (`pendingDecision` -> `saved` | `removed`)
- **المسار:** `POST /api/v1/academy/videos/decision`
- **الشرط على الخادم:**
  - Caller هو `teacherUid` المالك.
  - `state` الحالي هو `pendingDecision`.
  - القرار الجديد إما `"saved"` أو `"removed"`.
- **الطلب:**
```json
{
  "videoId": "vid_xyz789",
  "state": "saved"
}
```
- **الاستجابة (`data`):** كائن `TeacherVideoItem` المحدث.

### 1.5 نشر فيديو مسجل مباشرة
- **المسار:** `POST /api/v1/academy/videos`
- **الشرط على الخادم:** مستخدم لديه صفحة أستاذ منشورة؛ `sourceUrl` رابط `https://` مباشر غير مرتبط بيوتيوب.
- **الطلب:**
```json
{
  "title": "تمارين محلولة في النهايات",
  "description": "شرح مبسط مع أمثلة تطبيقية",
  "sourceUrl": "https://cdn.example.com/lessons/limits.mp4",
  "levelId": "high",
  "subjectId": "high-math"
}
```
- **الاستجابة (`data`):** `TeacherVideoItem` بحالة `origin: "upload"`, `state: "saved"`.

### 1.6 تفاعلات التلاميذ (`reactions/{targetId_uid}`)
- **المسار:** `POST /api/v1/academy/reactions`
- **الشرط على الخادم:**
  - مستخدم مصادق (غير مجهول).
  - تفاعل واحد لكل مستخدم على كل هدف (`video` أو `live`)، قابل للتبديل أو الإلغاء.
  - عند الإلغاء: يحذف الخادم الوثيقة `reactions/{targetId}_{uid}` أو يضع `type: null`، ويعيد ملخص العدّادات المحدث.
- **الطلب:**
```json
{
  "targetId": "vid_xyz789",
  "targetType": "video",
  "type": "useful"
}
```
  - القيم المسموحة لـ `type`: `"like"`, `"heart"`, `"useful"`, `"question"`, أو `null` للإلغاء.
- **الاستجابة (`data`):**
```json
{
  "targetId": "vid_xyz789",
  "counts": {
    "like": 4,
    "heart": 2,
    "useful": 7,
    "question": 1
  },
  "userReaction": "useful"
}
```

---

## 2. مجموعات Firestore وقواعد الأمان المقترحة

### 2.1 المجموعات الجديدة
1. `liveSessions/{id}`:
   `{ teacherUid, teacherName, title, levelId, subjectId, subject, streamUrl, status: 'scheduled'|'live'|'ended', startsAt, createdAt, updatedAt }`
2. `teacherVideos/{id}`:
   `{ teacherUid, title, description, sourceUrl, origin: 'live'|'upload', state: 'pendingDecision'|'saved'|'removed', liveSessionId, levelId, subjectId, createdAt, updatedAt }`
3. `reactions/{targetId_uid}`:
   `{ targetId, targetType: 'video'|'live', userId, type: 'like'|'heart'|'useful'|'question', updatedAt }`

### 2.2 قواعد Firestore المقترحة (Zero-Trust)
```javascript
match /liveSessions/{sessionId} {
  allow read: if isSignedIn();
  allow create, update, delete: if false; // الكتابة عبر /api/v1/academy/live-sessions* فقط
}

match /teacherVideos/{videoId} {
  allow read: if isSignedIn() && (
    resource.data.state == 'saved' ||
    (resource.data.teacherUid == request.auth.uid && resource.data.state == 'pendingDecision') ||
    isAdmin()
  );
  allow create, update, delete: if false; // الكتابة عبر /api/v1/academy/videos* فقط
}

match /reactions/{reactionId} {
  allow read: if isSignedIn();
  allow create, update, delete: if false; // الكتابة عبر /api/v1/academy/reactions فقط
}
```
> ملاحظة: بالنسبة لـ `curriculumNodes` يجب الإبقاء على القاعدة الصارمة: `status == 'published' && needsReview == false` للقراءة العامة.
