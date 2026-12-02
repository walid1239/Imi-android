# IMI 1-to-1 Calls Contract (`app/CALLS_CONTRACT.md`)

هذا المستند يحدّد العقد التقني الكامل لمكالمات الصوت والفيديو بين شخصين فقط داخل تطبيق Android (`com.walid.chat`) بدون خادم Cloud Functions (خطة Spark المجانية).

> **تنبيه مهم:** لم يتم تعديل ملف `/firestore.rules` في جذر المستودع. القواعد أدناه هي القواعد المطلوبة لتشغيل الإشارة المباشرة على خطة Spark المجانية.

---

## 1. نموذج بيانات Firestore (Signaling Schema)

### أ) وثيقة المكالمة: `calls/{callId}`
| الحقل | النوع | القيم / القيود | الوصف |
|---|---|---|---|
| `callerUid` | `string` | معرّف المتصل (`== request.auth.uid` عند الإنشاء) | الطرف المنشئ للمكالمة |
| `calleeUid` | `string` | معرّف المستقبل (`!= callerUid`) | الطرف المستدعى |
| `type` | `string` | `"audio"` \| `"video"` | نوع المكالمة |
| `state` | `string` | `"ringing"` \| `"connecting"` \| `"connected"` \| `"ended"` \| `"declined"` \| `"missed"` \| `"failed"` | حالة المكالمة وفق آلة الحالات |
| `offer` | `map?` | `{ type: "offer", sdp: string, from: uid, revision: int }` | عرض SDP (يدعم Perfect Negotiation وICE restart) |
| `answer` | `map?` | `{ type: "answer", sdp: string, from: uid, revision: int }` | رد SDP |
| `createdAt` | `timestamp` | `FieldValue.serverTimestamp()` | وقت إنشاء المكالمة (يُتحقق منه في مهلة الرنين 45 ثانية) |

### ب) مجموعة المرشحات الفرعية: `calls/{callId}/candidates/{candidateId}` (Trickle ICE)
| الحقل | النوع | القيود | الوصف |
|---|---|---|---|
| `revision` | `int` | موجب ويساوي `calls/{callId}.offerRevision` وقت الكتابة | إصدار SDP الذي ينتمي إليه المرشح |
| `from` | `string` | يحدد من جهة الاستقبال من خلال مسار المرسل؛ لا يُقبل كحقل موثوق من العميل | مرسل المرشح
| `candidate` | `string` | `1..4096` حرف | نص ICE candidate |
| `sdpMid` | `string` | `0..256` حرف | معرّف الـ Media ID |
| `sdpMLineIndex` | `int` | `0..65535` | فهرس سطر الوسائط |

كل مرشح ICE في `callerCandidates` و`calleeCandidates` و`candidates` يحمل `revision` مطابقاً لـ `offerRevision` الحالي. تُرفض المرشحات القديمة أو المستقبلية، ويُصفّى العميل المرشحات المستلمة إلى الإصدار النشط. تُصفّ المرشحات المحلية مؤقتاً حتى يثبت الخادم نشر إصدار SDP الجديد.

### ج) دورة الحياة والتنظيف وتقليل الكتابات والقيود المحلية (Spark Quota & Anti-Spam)
- **مستمع المكالمات الواردة (التطبيق مفتوح فقط):** يُفتح **مستمع واحد فقط** على `calls` بشرط `calleeUid == uid` و`state == "ringing"` مع `orderBy("createdAt", DESCENDING)` و`limit(1)` عند تسجيل الدخول ووجود التطبيق في الواجهة (`Lifecycle.Event.ON_START`)، ويُغلق فوراً عند الانتقال للخلفية (`ON_STOP`) أو تسجيل الخروج عبر `stopListeningForIncoming()`. يتطلّب هذا الاستعلام فهرساً مركباً `(calleeUid ASC, state ASC, createdAt DESC)`.
  - **كلفة الحصة (Spark Quota):** عند الفتح في الواجهة يستهلك قراءة أولية واحدة للتحقق (حتى عند 0 نتائج) + قراءة واحدة لكل مكالمة واردة مطابقة ضمن `limit(1)`، وصفر قراءات أثناء الخلفية لأن المستمع يُغلق تماماً.
- **مستمعات جلسة المكالمة:** لا تُفتح مستمعات `calls/{callId}` و`calls/{callId}/candidates` إلا أثناء وجود مكالمة نشطة وتُزال فور الانتهاء عبر `awaitClose`.
- لا تُكتب إحصائيات `getStats` أو نبضات Heartbeat في Firestore (التسجيل محلي فقط لنوع المرشح المختار `host` / `srflx` / `relay`؛ يُحظر تماماً تسجيل SDP أو عناوين IP للمرشحات أو أي توكن في Logcat).
- **الوثائق العالقة (Stale `ringing`):** يتجاهل العميل أي وثيقة `state == "ringing"` أقدم من **60 ثانية** استناداً إلى `createdAt` من الخادم مقارنة بوقت الخادم (`ServerClock` من ترويسة HTTP `Date` في طلب `HEAD` على `/api/v1/status` أو `firestore.googleapis.com` مع رفض إعادة التوجيه `302` وربط الفارق بمؤقت `SystemClock.elapsedRealtime`). عند فشل طلب الخادم (`302` أو انقطاع الشبكة)، يعتمد العميل على آخر وقت موثّق لسنابشوت Firestore (`!isFromCache`) مع هامش **15 ثانية** بحيث لا يقبل الوثائق القديمة ولا يتجاهل المكالمات الحية، ويعتبر الوثائق المتجاوزة `missed` محلياً دون كتابة إضافية على Firestore.
- **مكافحة الإزعاج والتداخل في العميل (UX فقط):** قيد العميل بحد أقصى **3 مكالمات صادرة في الدقيقة** لنفس الطرف (`OutgoingCallRateLimiter`) هو **لتحسين تجربة المستخدم فقط**؛ أما **الحماية الفعلية ومنع الإساءة فتقعان على عاتق الخادم وقواعد أمان Firestore**. كما يُمنع في العميل بدء مكالمة جديدة ما دامت المكالمة السابقة جارية أو قيد الإنهاء.
- **إدارة الصوت والموارد:** يُطلب `AudioFocus` (`AUDIOFOCUS_GAIN_TRANSIENT`) عند القبول والبدء ويُفرَج عند الإنهاء أو الفشل، مع إيقاف التقاط الكاميرا فور انتهاء المكالمة والحفاظ على `PeerConnection` عبر `WebRtcCallViewModel` دون تسريب عند الدوران أو الرجوع.
- بعد مهلة رنين **45 ثانية** دون رد، ينتقل الطرف المتصل إلى `missed` ثم يُحذف محتوى `calls/{callId}/candidates/*` والوثيقة `calls/{callId}`.
- عند الرفض (`declined`) أو الإنهاء (`ended`) أو الفشل (`failed`)، تُحذف وثائق المرشحات دفعة واحدة (`WriteBatch`) ثم وثيقة المكالمة.

---

## 2. قواعد أمان Firestore المطلوبة (Spark-Free / الطرفان فقط)

```javascript
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    function isSignedInUser() {
      return request.auth != null && request.auth.token.firebase.sign_in_provider != 'anonymous';
    }

    function isCallParticipantData(data) {
      return isSignedInUser()
        && data.callerUid is string
        && data.calleeUid is string
        && data.callerUid != data.calleeUid
        && (request.auth.uid == data.callerUid || request.auth.uid == data.calleeUid);
    }

    function isValidStateTransition(oldState, newState) {
      return (oldState == 'ringing' && newState in ['connecting', 'connected', 'declined', 'missed', 'ended', 'failed'])
        || (oldState == 'connecting' && newState in ['connected', 'ended', 'failed'])
        || (oldState == 'connected' && newState in ['connecting', 'ended', 'failed']);
    }

    match /calls/{callId} {
      allow read: if isCallParticipantData(resource.data);

      allow create: if isSignedInUser()
        && request.resource.data.keys().hasOnly(['callerUid', 'calleeUid', 'type', 'state', 'createdAt'])
        && request.resource.data.callerUid == request.auth.uid
        && request.resource.data.calleeUid is string
        && request.resource.data.calleeUid.size() > 0
        && request.resource.data.calleeUid != request.auth.uid
        && request.resource.data.type in ['audio', 'video']
        && request.resource.data.state == 'ringing'
        && request.resource.data.createdAt == request.time;

      allow update: if isCallParticipantData(resource.data)
        && request.resource.data.callerUid == resource.data.callerUid
        && request.resource.data.calleeUid == resource.data.calleeUid
        && request.resource.data.type == resource.data.type
        && request.resource.data.createdAt == resource.data.createdAt
        && request.resource.data.diff(resource.data).affectedKeys().hasOnly(['state', 'offer', 'answer'])
        && (
          !request.resource.data.diff(resource.data).affectedKeys().hasAny(['state'])
          || isValidStateTransition(resource.data.state, request.resource.data.state)
        )
        && (
          !request.resource.data.diff(resource.data).affectedKeys().hasAny(['offer'])
          || (
            request.resource.data.offer is map
            && request.resource.data.offer.keys().hasOnly(['type', 'sdp', 'from', 'revision'])
            && request.resource.data.offer.type == 'offer'
            && request.resource.data.offer.from == request.auth.uid
            && request.resource.data.offer.sdp is string
            && request.resource.data.offer.sdp.size() > 0
            && request.resource.data.offer.sdp.size() <= 200000
            && request.resource.data.offer.revision is int
          )
        )
        && (
          !request.resource.data.diff(resource.data).affectedKeys().hasAny(['answer'])
          || (
            request.resource.data.answer is map
            && request.resource.data.answer.keys().hasOnly(['type', 'sdp', 'from', 'revision'])
            && request.resource.data.answer.type == 'answer'
            && request.resource.data.answer.from == request.auth.uid
            && request.resource.data.answer.sdp is string
            && request.resource.data.answer.sdp.size() > 0
            && request.resource.data.answer.sdp.size() <= 200000
            && request.resource.data.answer.revision is int
          )
        );

      allow delete: if isCallParticipantData(resource.data);

      match /candidates/{candidateId} {
        allow read, delete: if isCallParticipantData(
          get(/databases/$(database)/documents/calls/$(callId)).data
        );

        allow create: if isCallParticipantData(
          get(/databases/$(database)/documents/calls/$(callId)).data
        )
          && get(/databases/$(database)/documents/calls/$(callId)).data.state in ['ringing', 'connecting', 'connected']
          && request.resource.data.keys().hasOnly(['from', 'candidate', 'sdpMid', 'sdpMLineIndex'])
          && request.resource.data.from == request.auth.uid
          && request.resource.data.candidate is string
          && request.resource.data.candidate.size() > 0
          && request.resource.data.candidate.size() <= 4096
          && request.resource.data.sdpMid is string
          && request.resource.data.sdpMid.size() <= 256
          && request.resource.data.sdpMLineIndex is int
          && request.resource.data.sdpMLineIndex >= 0
          && request.resource.data.sdpMLineIndex <= 65535;

        allow update: if false;
      }
    }
  }
}
```

---

## 3. عقد خادم TURN المؤقت (`POST /api/v1/calls/turn-credentials`)

- **العَلَم في العميل:** `ImiApiClient.CALLS_TURN_ENABLED = false` افتراضياً لأن المسار غير منشور على الخادم بعد.
- **الترتيب:** تُستخدم خوادم STUN المجانية أولاً (`stun:stun.l.google.com:19302`, `stun:stun1.l.google.com:19302`)، وعند تفعيل `CALLS_TURN_ENABLED = true` يطلب العميل بيانات TURN عبر `ImiApiClient` مع رمز `Bearer`.

### الطلب (Request)
```http
POST /api/v1/calls/turn-credentials HTTP/1.1
Authorization: Bearer <Firebase_ID_Token>
Accept: application/json
Content-Type: application/json; charset=utf-8

{}
```

### الاستجابة المتوقعة (Response 200 OK)
```json
{
  "ok": true,
  "data": {
    "urls": [
      "turn:turn.example.com:3478?transport=udp",
      "turns:turn.example.com:5349?transport=tcp"
    ],
    "username": "1764400000:uid_caller",
    "credential": "<ephemeral_hmac_credential>",
    "ttl": 3600
  }
}
```
- `urls`: نص واحد أو مصفوفة نصوص بصيغة `turn:` / `turns:` / `stun:` / `stuns:` فقط.
- `username` و`credential`: بيانات اعتماد مؤقتة (Ephemeral HMAC) غير مخزنة في الشيفرة.
- `ttl`: مدة الصلاحية بالثواني (عدد صحيح).

---

## 4. عقد إشعار المكالمة الواردة والتطبيق مغلق (FCM Data Push)

لرنين المكالمة الواردة عند إغلاق التطبيق أو وجوده في الخلفية، يرسل الخادم رسالة FCM `data` عالية الأولوية إلى جهاز `calleeUid`، ويستقبلها `ImiMessagingService` على القناة `imi_calls` (`ImiNotificationHelper.CHANNEL_CALLS`):

```json
{
  "type": "call",
  "callId": "<call_doc_id>",
  "chatId": "<direct_conversation_id>",
  "senderUid": "<callerUid>",
  "senderName": "<callerDisplayName>",
  "callType": "audio | video"
}
```

> **ملاحظة صادقة:** هذا الجزء يعتمد على وجود مسار دفع على الخادم؛ حالياً يعمل استقبال المكالمات الواردة داخل التطبيق المفتوح عبر مستمع Firestore فقط، ولا يعمل الإيقاظ في الخلفية قبل توفير مسار الدفع الخادمي.

---

## 5. عقد إنشاء المكالمة عبر الخادم اختيارياً (`POST /api/v1/calls/start`)

- **العَلَم في العميل:** `ImiApiClient.CALLS_START_VIA_API = false` افتراضياً لأن هذا المسار **غير موجود في الخادم بعد**.
- عند التفعيل مستقبلاً (`CALLS_START_VIA_API = true`)، ينشئ العميل المكالمة عبر `ImiApiClient` مع رمز `Bearer` بدلاً من الكتابة المباشرة في `calls/{callId}`، ليتمكّن الخادم من فرض حدود المعدل وإرسال إشعار FCM معاً.

### الطلب (Request)
```http
POST /api/v1/calls/start HTTP/1.1
Authorization: Bearer <Firebase_ID_Token>
Accept: application/json
Content-Type: application/json; charset=utf-8

{
  "calleeUid": "<uid_callee>",
  "type": "audio"
}
```
- `type`: `"audio"` أو `"video"`.

### الاستجابة المتوقعة (Response 200 OK)
```json
{
  "ok": true,
  "data": {
    "callId": "<generated_call_id>"
  }
}
```
- في حالات الرفض أو تجاوز الحد يعيد الخادم `ok: false` مع رسالة خطأ (مثل `429 Too Many Requests` أو `403 Forbidden`).

> **ملاحظة صادقة:** مسار `POST /api/v1/calls/start` غير منشور في الخادم حالياً؛ يبقى `CALLS_START_VIA_API = false` ويعمل التطبيق حالياً بالكتابة المباشرة في Firestore ضمن القواعد الموثقة أعلاه.
