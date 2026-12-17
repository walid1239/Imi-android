# إعداد Firebase لتطبيق IMI

المشروع يستخدم الحزمة Android التالية: `com.walid.chat`.

## إعداد التطبيق في Firebase Console

1. افتح مشروع Firebase المقصود: `imi-indroid`.
2. من Project settings > Your apps، أضف تطبيق Android بالحزمة الدقيقة `com.walid.chat` (أو اختره إذا كان موجوداً).
3. نزّل ملف `google-services.json` الخاص بهذا التطبيق.
4. إعداد Firebase الحالي يستخدم Anonymous مؤقتاً للبناء والاختبار فقط؛ لا تعتبره تسجيل IMI النهائي برقم الهاتف.
5. أنشئ Firestore Database وStorage في المنطقة التي تختارها للمشروع.
6. لا تضع مفاتيح Service Account أو مفاتيح Admin داخل التطبيق أو المستودع.

## مكان الملف

ضع الملف محلياً في:

```
app/google-services.json
```

لا ترفع الملف إلى GitHub العام. لا يحتوي ملف إعداد Android عادةً على مفتاح Admin، لكنه يعرّف التطبيق ومشروع Firebase. أصبح Gradle يفعّل Google Services تلقائياً عند وجود الملف. ولتفعيل Firebase في بناء GitHub Actions، أضف GitHub Actions secret باسم `GOOGLE_SERVICES_JSON_BASE64` وقيمته محتوى الملف بعد ترميزه Base64 (على جهازك نفّذ `base64 -w 0 google-services.json`). يدعم workflow أيضاً السر `GOOGLE_SERVICES_JSON` بصيغة JSON مباشرة، ويقبل JSON أو Base64 في السر الأول مع إعطائه الأولوية. يقرأ workflow السر وينشئ `app/google-services.json` مؤقتاً أثناء البناء. إذا لم تضف السر، يستمر البناء لكن التطبيق لن يتصل بمشروع Firebase.

## حالة تسجيل الدخول وقرار WhatsApp OTP

**الحالة الحالية:** التطبيق ما زال يستخدم Firebase Anonymous Authentication لإنشاء UID مؤقت أثناء التطوير. هذا لا يثبت رقم الهاتف، ولا يحقق قرار المنتج النهائي الذي اختاره صاحب المشروع: التسجيل والتحقق عبر WhatsApp OTP.

**المطلوب قبل إطلاق الحسابات الحقيقية:** إنشاء خادم موثوق (Cloud Functions أو Cloud Run) يتصل بـ WhatsApp Business Cloud API باستخدام قالب Authentication معتمد، ويحفظ الأسرار على الخادم فقط، ويطبق انتهاء صلاحية الرمز ومحاولات محدودة ومعدل إرسال مضبوطاً، ثم ينشئ Firebase Custom Token بعد التحقق. لا يجوز وضع Meta access token أو Firebase Admin credentials داخل APK أو مستودع GitHub.

**لا تدّعِ أن OTP يعمل حالياً:** واجهة الهاتف تعرض حالة توضيحية فقط؛ لا يتم إرسال رمز WhatsApp أو توثيق الرقم بعد. يجب أيضاً تصميم ربط حسابات Anonymous الموجودة بحسابات الهاتف دون فقد بياناتها قبل استبدال آلية الجلسة.

## ما يجب التحقق منه قبل النشر

- تأكد أن `project_id` في الملف هو `imi-indroid`.
- تأكد أن `package_name` هو `com.walid.chat`.
- لا تعتبر نجاح بناء APK دليلاً على اتصال Firebase؛ يجب أن يحتوي البناء على إعداد التطبيق الصحيح وأن ينجح اختبار تسجيل الدخول من جهاز فعلي.
- قبل الإنتاج، أكمل خادم WhatsApp OTP وFirebase Custom Token واختبر تدفق التسجيل والاستعادة على جهازين.
- لا تنشر قواعد Firebase إلى الإنتاج قبل اختبارها على المشروع الصحيح ومراجعة مخطط الصداقة.
- يتم تفعيل Google Services Gradle plugin تلقائياً عند وجود الإعداد. شغّل التطبيق على جهازين لاختبار UID والمحادثات بينهما.
- لا تعتمد APK من نوع Debug كإصدار إنتاج. يتطلب توقيع Release توفير `IMI_KEYSTORE_PATH` و`IMI_KEYSTORE_PASSWORD` و`IMI_KEY_ALIAS` و`IMI_KEY_PASSWORD` في بيئة بناء موثوقة، دون حفظ قيمها في المستودع.
