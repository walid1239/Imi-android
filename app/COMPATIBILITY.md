# تقرير التوافق النهائي وفحص قواعد الأمان داخل `app/`

- **التطبيق / الوحدة:** `app/` (`applicationId = "com.walid.chat"`)
- **الإصدار في `app/build.gradle.kts`:** `versionName = "1.0.1"`، `versionCode = 2`
- **عدد الملفات داخل `app/` عبر `find app -type f -not -path 'app/build/*' | wc -l`:** `123` ملفاً (بما فيها `app/COMPATIBILITY.md` و`FirestoreContractAndWriteGuardTest.kt`).
- **نطاق التعديل:** داخل مجلد `app/` فقط؛ لم يُعدَّل أي ملف في `web/` أو `firestore.rules` أو `.github/workflows/`، ولا يوجد `app/google-services.json` أو أي مفاتيح/تواقيع سرية.

---

## 1) إزالة Firebase Storage وCloud Functions (التوافق الكامل مع Firebase Spark)

- نتيجة فحص الشيفرة والإعدادات (`grep -rnE "FirebaseStorage|StorageMetadata|firebase-storage|com\.google\.firebase\.storage|storage\.reference|firebase-functions|FirebaseFunctions|HttpsCallable|cloudfunctions" app/src app/build.gradle.kts app/GITHUB_BUILD_NOTES.md`): **0 نتائج (`Exit code 1`)**.
- أُزيلت تبعيتا `com.google.firebase:firebase-storage` و`com.google.firebase:firebase-functions` بالكامل؛ التطبيق يعتمد فقط على خدمات خطة **Spark** المجانية (`firebase-auth`, `firebase-firestore`, `firebase-messaging`) مع الخادم الخارجي `ImiApiClient`.
- أُزيلت كل استدعاءات الرفع/التنزيل من Storage في `SocialAcademyRepository.kt` و`FirebaseChatRepository.kt` و`AcademyRepositories.kt` (`AcademyUrlHelper`) وواجهات `ProfileNotificationsScreen.kt` و`FirebaseChatsScreen.kt` و`ChatRoomScreen.kt` و`ReelsScreen.kt`:
  - الصورة الشخصية: تُعرض الأحرف الأولى للاسم عند غياب رابط `https://` مباشر.
  - مرفقات الدردشة ورفع Reels والملف الشخصي: تُرجع فشلاً صريحاً (`UnsupportedOperationException`) برسائل عربية واضحة دون رفع ملفات مباشر.

---

## 2) مطابقة مسارات `ImiApiClient` مع `web/src/app/api/v1/` (`0` مسارات مخترعة)

- نتيجة فحص الشيفرة الرئيسية (`grep -rnE "/api/v1/academy/|/api/v1/calls/|/api/v1/notifications/|/api/v1/reels/(prepare|submit)" app/src/main/`): **0 نتائج (`Exit code 1`)**.
- تم تقييد `ImiApiHttp.allowedPaths` في `ImiApiClient.kt` على **المسارات الـ 16 الفعلية الموجودة في `web/src/app/api/v1/` (غير المعتمدة على Storage)** فقط:
  - `/api/v1/status`
  - `/api/v1/account/delete`
  - `/api/v1/friends/requests`, `/api/v1/friends/requests/accept`, `/api/v1/friends/requests/reject`, `/api/v1/friends/remove`
  - `/api/v1/users/block`, `/api/v1/users/unblock`
  - `/api/v1/conversations/direct`, `/api/v1/conversations/groups`, `/api/v1/conversations/groups/members`
  - `/api/v1/reels/review`
  - `/api/v1/teachers/applications`, `/api/v1/teachers/profile`
  - `/api/v1/admin/teachers/review`, `/api/v1/admin/curriculum/publish`
- أُزيلت من `ImiApiClient.kt` كل المسارات غير الموجودة (`/api/v1/calls/*`, `/api/v1/academy/*`, `/api/v1/notifications/*`) وأُثبت هذا المنع في `ImiApiHttpTest.kt` و`PushContractAndClientTest.kt` و`WebRtcCallingTest.kt`.

---

## 3) مراجعة المجالات الخمسة (ما هو مدعوم فعلياً وما ينقصه API)

1. **تسجيل الدخول والحساب (`AuthScreen`, `FirebaseBootstrap`, `SocialAcademyRepository`):**
   - **مدعوم فعلياً:** تسجيل الدخول ببريد Gmail مع تحقق البريد أو عبر Google Credential Manager (`GetSignInWithGoogleOption`)، رفض الحسابات المجهولة، تهيئة/تحديث `users/{uid}` و`publicProfiles/{uid}` وفق قواعد `firestore.rules`، وحذف الحساب عبر `/api/v1/account/delete`، وقراءة صلاحية الإدارة عبر Firebase ID Token custom claim (`admin == true`) بدلاً من قراءة `admins/{uid}` المرفوضة.
2. **المحادثات والأصدقاء (`FirebaseChatRepository`, `SocialAcademyRepository`, `ChatRoomBars`):**
   - **مدعوم فعلياً:** إنشاء محادثة ثنائية (`/api/v1/conversations/direct`) ومجموعات (`/api/v1/conversations/groups`) وإضافة أعضاء (`/api/v1/conversations/groups/members`)، طلبات الصداقة والحظر وإلغاؤه والحالة النصية عبر `/api/v1/*`، وإرسال الرسائل النصية وتحديث الحضور (`presence`) وإيصالات القراءة/التسليم (`readReceipts`, `deliveryReceipts`, `typing`) مباشرة وفق `firestore.rules`.
   - **غير متاح حالياً:** إرسال المرفقات والملفات/الصوتيات عبر Storage (أُزيل نهائياً).
3. **الأكاديمية (`AcademyRepositories`, `AcademyLiveAndTeacherViews`, `SocialAcademyRepository`):**
   - **مدعوم فعلياً:** استعراض المنهاج المنشور (`curriculumNodes`)، طلب الانضمام كأستاذ (`/api/v1/teachers/applications`)، إنشاء/تحديث صفحة الأستاذ المهنية (`/api/v1/teachers/profile` عبر `SocialAcademyRepository.saveTeacherProfile` بحد أدنى 30 حرفاً للنبذة)، مراجعة الإدارة للمعلمين والمنهاج وReels، ومشاهدة البثوث ومحتوى الأساتذة المتاح في `teacherLiveSessions` و`teacherContent`.
   - **ينقصه API في `web/`:** إنشاء/تحديث حالة البث المباشر (`createLiveSession`, `updateLiveSessionStatus`)، نشر/حسم تسجيلات الفيديو (`publishRecordedVideo`, `decidePostLiveVideo`)، والتفاعلات (`toggleReaction`) — لا توجد مسارات `/api/v1/academy/*` في الخادم، لذا تفشل هذه العمليات بصراحة (`UnsupportedOperationException`) دون كتابة مباشرة مخالفة لـ `firestore.rules`.
4. **المكالمات (`CallSignalingRepository`, `CallsScreen`, `ChatRoomBars`, `WebRtcCallingTest`):**
   - **مدعوم محلياً/بقواعد محدودة:** الاتصال الهاتفي المباشر بجهات اتصال الهاتف ودعوة الأصدقاء، وتبادل `offer`/`answer`/`callerCandidates`/`calleeCandidates` فقط لجلسة قائمة يملكها الخادم.
   - **ينقصه API في `web/`:** إنشاء المكالمات وتغيير حالتها وتزويد خوادم TURN عبر الخادم (`ImiApiClient.CALLS_BACKEND_SUPPORTED = false`) — أُزيلت مسارات `/api/v1/calls/*` غير الموجودة وأُخفيت أزرار مكالمات WebRTC غير القابلة للتشغيل في `CallsScreen` و`ChatRoomBars` مع إظهار حالة صريحة في `CallsScreen`.
5. **الإشعارات (`FirebaseBootstrap`, `ImiMessagingService`, `SocialAcademyRepository`):**
   - **مدعوم فعلياً:** تهيئة قنوات الإشعارات، حفظ توكن FCM في `users/{uid}/fcmTokens/{tokenId}` بالمفاتيح المطابقة لـ `firestore.rules:93-107` (`['token', 'createdAt', 'updatedAt']` عند الإنشاء و`['updatedAt']` عند التحديث)، قراءة `users/{uid}/notifications` وتحديث `readAt`.
   - **ينقصه API في `web/`:** إرسال إشعارات Push للآخرين عبر خادم (`ImiApiClient.NOTIFICATIONS_DISPATCH_SUPPORTED = false`) لعدم توفر مسارات `/api/v1/notifications/*`.

---

## 4) نتيجة البناء والاختبارات الأخيرة

الأمر المنفّذ:
```bash
gradle --no-daemon -PIMI_API_BASE_URL=https://imi-api-preview.vercel.app testDebugUnitTest assembleDebug
```
النتيجة:
- `BUILD SUCCESSFUL in 1m 34s` (`45 actionable tasks: 10 executed, 35 up-to-date`)
- تقارير XML تحت `app/build/test-results/testDebugUnitTest/`: **20 حزمة اختبار (`suites=20`)، 110 اختباراً (`tests=110`)، 0 فشل (`failures=0`)، 0 أخطاء (`errors=0`)، 1 متخطّى (`skipped=1`).**

> **تنبيه صادق حول APK والتصدير:** البناء الحالي تم بدون `app/google-services.json` (يُحقن `preview-dummy.apps.googleusercontent.com` كقيمة اختبارية)، ولذلك فإن مخرج `assembleDebug` مخصّص **للتحقق البرمجي والاختبار فقط** وليس APK حياً قابلاً للتشغيل بين هاتفين ببيانات Firebase الفعلية. كما تم تعديل ملفات `app/` بالكامل على القرص لتصدير ZIP من قائمة الإعدادات في AI Studio دون المساس بأي ملف خارج `app/`.
