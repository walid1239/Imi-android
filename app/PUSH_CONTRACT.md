# عقد واجهة إشعارات الدفع الفورية (IMI Push Notifications Contract)

هذا العقد البرمجي موجّه لوكيل ChatGPT المسؤول عن جهة الخادم (`web/` و `functions/` و `docs/API_CONTRACT.md`) لتوافق كامل مع تطبيق Android في `app/`.

---

## 1. المعمارية العامة ومبدأ الأمان
- تطبيق Android يحتوي على العميل ومستقبل الإشعارات `ImiMessagingService` وقنوات الإشعار (`imi_messages`, `imi_calls`, `imi_academy`) وميزة الرد المباشر السريع من الإشعار دون فتح التطبيق (`RemoteInput`).
- تطبيق Android يرسل توكن الجهاز (`fcm_token`) للخادم عند التوليد أو التجديد.
- إرسال الإشعار الفعلي عبر FCM يمر حصرياً عبر الـ Backend الموثوق (أو Cloud Functions المجانية أو سيرفر Node.js) باستخدام Firebase Admin SDK لمنع كشف مفاتيح السيرفر (Server Key / Service Account) في تطبيق العميل.
- في جهة العميل (`app/src/main/java/com/walid/chat/data/repository/ImiApiClient.kt`)، حقل الأمان `NOTIFICATIONS_DISPATCH_ENABLED = false` معطل مؤقتاً وسيفعله التطبيق بمجرد نشر الخادم لهذه المسارات.

---

## 2. نقاط النهاية (API Endpoints)

### 2.1 تسجيل توكن الجهاز (Register Push Token)
- **المسار:** `POST /api/v1/notifications/token`
- **الترويسات (Headers):**
  - `Authorization: Bearer <Firebase_ID_Token>`
  - `Content-Type: application/json`
- **جسم الطلب (Request Body):**
```json
{
  "token": "dGhpcyBpcyBhIHNhbXBsZSBmY20gdG9rZW4gZnJvbSBhbmRyb2lk...",
  "platform": "android"
}
```
- **الاستجابة الناجحة (HTTP 200):**
```json
{
  "ok": true,
  "data": {
    "registered": true,
    "updatedAt": 1740000000000
  }
}
```
- **سلوك الخادم:**
  - يتم ربط التوكن بالـ UID المستخرج من الـ ID Token في مجموعة `userTokens/{uid}` أو حقل `fcmTokens: FieldValue.arrayUnion(token)` في وثيقة المستخدم.
  - تنظيف التوكنات القديمة أو منتهية الصلاحية تلقائياً عند إرجاع Firebase خطأ `UNREGISTERED`.

---

### 2.2 إرسال إشعار للمستلمين في المحادثة (Send Push to Recipients)
- **المسار:** `POST /api/v1/notifications/push`
- **الترويسات:**
  - `Authorization: Bearer <Firebase_ID_Token>`
  - `Content-Type: application/json`
- **جسم الطلب (Request Body):**
```json
{
  "chatId": "conv_direct_xyz123",
  "messageId": "msg_abc789"
}
```
- **الاستجابة الناجحة (HTTP 200):**
```json
{
  "ok": true,
  "data": {
    "sentCount": 1,
    "chatId": "conv_direct_xyz123",
    "messageId": "msg_abc789"
  }
}
```

---

## 3. بنية حمولة FCM المطلوبة لتطبيق Android (Data Payload Schema)
لضمان عمل نمط `MessagingStyle` والتجميع الذكي (Grouping) والرد السريع (Inline Direct Reply) وكتم الإشعار إذا كانت المحادثة مفتوحة، يجب أن تتضمن حمولة FCM حقول الـ `data` التالية:

```json
{
  "message": {
    "token": "RECIPIENT_FCM_TOKEN",
    "data": {
      "chatId": "conv_direct_xyz123",
      "messageId": "msg_abc789",
      "senderUid": "SENDER_USER_UID",
      "senderName": "رشيد العلمي",
      "text": "وعليكم السلام، كيف حالك؟",
      "type": "message",
      "timestamp": "1740000000000"
    },
    "android": {
      "priority": "high",
      "notification": {
        "channel_id": "imi_messages",
        "title": "رشيد العلمي",
        "body": "وعليكم السلام، كيف حالك؟"
      }
    }
  }
}
```

### أنواع الإشعارات الأخرى (`type`):
- `"call"`: إشعار مكالمة واردة (لقناة `imi_calls`).
- `"academy"`: إشعار بث مباشر جديد أو تحديث درس (لقناة `imi_academy`).

---

## 4. رموز الأخطاء وحدود الاستخدام (Error Codes & Rate Limits)
- **HTTP 401 Unauthorized:** الـ ID Token منتهي أو غير صالح.
- **HTTP 403 Forbidden:** المرسل ليس عضواً في المحادثة المحددة.
- **HTTP 404 Not Found:** المحادثة أو الرسالة غير موجودة.
- **HTTP 429 Too Many Requests:** تجاوز حد الإرسال (الحد الموصى به: 20 إشعار/دقيقة لكل مستخدم).
- **HTTP 500 / 503:** خطأ خادم أو عدم توفر خدمة FCM.
