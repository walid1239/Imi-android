# عقد واجهة إشعارات الدفع الفورية (IMI Push Notifications Contract)

هذا العقد البرمجي موجّه لوكيل ChatGPT المسؤول عن جهة الخادم (`web/` و `functions/` و `docs/API_CONTRACT.md`) لتوافق كامل مع تطبيق Android في `app/`.

---

## 1. المعمارية العامة ومبدأ الأمان
- تطبيق Android يحتوي على العميل ومستقبل الإشعارات `ImiMessagingService` وقنوات الإشعار (`imi_messages`, `imi_calls`, `imi_academy`) وميزة الرد المباشر السريع من الإشعار دون فتح التطبيق (`RemoteInput`).
- تطبيق Android يرسل توكن الجهاز (`fcm_token`) للخادم عند التوليد أو التجديد.
- إرسال الإشعار الفعلي عبر FCM يمر حصرياً عبر Next.js Route Handler في `web/src/app/api/v1/notifications/push/route.ts` على Vercel باستخدام Firebase Admin SDK. لا تستخدم Cloud Functions ولا تُضمّن مفاتيح السيرفر أو Service Account في تطبيق Android أو المستودع.
- في جهة العميل (`app/src/main/java/com/walid/chat/data/repository/ImiApiClient.kt`)، `NOTIFICATIONS_DISPATCH_SUPPORTED = false` حالياً، لأن النطاق `imi-api-preview.vercel.app` ما زال يشير إلى نشر قديم لا يحتوي مسار إشعارات المحادثات. يبقى تفعيل العميل مؤجلاً حتى نشر نسخة Preview الجديدة والتحقق من المسار. بعد ذلك يبقى إرسال FCM محمياً بمتغير الخادم `NOTIFICATIONS_DISPATCH_ENABLED=true`؛ وإذا لم يُضبط، تُحفظ الإشعارات داخل صندوق المستخدم دون إرسال FCM.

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
  - يقرأ الخادم أعضاء المحادثة والرسالة ويتحقق أن المرسل هو صاحب الرسالة وعضو في المحادثة.
  - يستبعد أي مستلم حظر المرسل أو حظره المرسل.
  - يقرأ توكنات المستلمين من `users/{uid}/fcmTokens/{token}` فقط بواسطة Admin SDK.
  - ينظف التوكنات غير الصالحة عند إرجاع Firebase خطأ `UNREGISTERED`.
  - يرسل Data-only payload حتى ينشئ Android الإشعار الخاص عبر `ImiMessagingService` دون إظهار نص الرسالة تلقائياً بواسطة نظام Android.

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
