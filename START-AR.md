# ابدأ هنا | IMI

الكود جاهز لإدخال إعداداتك. لم نصل إلى حساباتك أو ننشر إصدارًا. لا تفعّل الفوترة أو تجربة مدفوعة. إذا طلبت خدمة ترقية فتوقّف. هذا الدليل يسبق أي تعليمات قديمة متعارضة في الحزمة.

## 1. Firebase

- افتح [مشروع imi-indroid](https://console.firebase.google.com/project/imi-indroid/overview) بحساب المالك وتأكد من المعرّف ورقم المشروع. القيمة المبدئية 135769436246 مأخوذة من الكود. لا تستخدم ملف مشروع آخر.
- من إعدادات المشروع اختر تطبيق Android المطابق لـ com.walid.chat وضع ملفه باسم app/google-services.json. من تطبيق الويب انسخ إعداداته إلى الملف المحلي في الخطوة التالية.
- فعّل البريد وكلمة المرور في Authentication وعطّل المجهول والدخول بالروابط ومزوّدي الدخول الآخرين. أضف نطاق موقعك المملوك إلى النطاقات المعتمدة. راجع أثر ذلك على الحسابات القديمة قبل التغيير.
- يستخدم المشروع Firestore بقاعدة (default). راجع قواعد الوصول والفهارس قبل النشر. اختبر التسجيل والاستعادة بحسابين تملكهما. لا ترفع ملفات مفاتيح خاصة إلى المستودع.

## 2. أنشئ ملف الإعدادات المحلي

استخدم Node.js 22 حديثًا. على Windows شغّل CHECK-IMI.cmd من المجلد المفكوك. يمكنك ترك الرابط فارغًا في أول مرة. أو من جذر المشروع شغّل

```sh
node scripts/handoff.mjs --init
```

ينشئ web/.env.local عند غيابه ويولّد CONTACTS_HMAC_SECRET عشوائيًا على جهازك. احتفظ به بنسخة خاصة ثابتة. إذا كان لديك دليل هاتف يعمل أصلًا فاستخدم سرّه الحالي قبل تشغيله، فتغييره يؤثر في مطابقة الأرقام. لا ترسل الملف لأحد. إذا كان موجودًا مسبقًا فلن تُعدّله الأداة. استخدم web/.env.example مرجعًا للحقول الناقصة.

| إعداد تطبيق الويب في Firebase | الحقل في web/.env.local |
|---|---|
| apiKey | NEXT_PUBLIC_FIREBASE_API_KEY |
| appId | NEXT_PUBLIC_FIREBASE_APP_ID |
| projectId | NEXT_PUBLIC_FIREBASE_PROJECT_ID وFIREBASE_PROJECT_ID |
| messagingSenderId | NEXT_PUBLIC_FIREBASE_MESSAGING_SENDER_ID |
| authDomain | NEXT_PUBLIC_FIREBASE_AUTH_DOMAIN |
| storageBucket | NEXT_PUBLIC_FIREBASE_STORAGE_BUCKET |

## 3. GitHub

ارفع محتويات المجلد المفكوك إلى مستودعك الخاص مع المجلد المخفي .github وملف .gitignore. استخدم Git وتحقق من قائمة الملفات قبل رفعها. لا ترفع ZIP كاملًا بدل المصدر. لا ترفع .env.local أو google-services.json أو ملفات التوقيع. عند تحديث مشروع موجود ابدأ بفرع مراجعة وراجع ربط النشر الخارجي قبل الدفع.

- إجراءات GitHub الأربع في هذه النسخة تعمل يدويًا. راجع حدود حسابك المجانية قبل التشغيل. قد تكون هناك تكاملات خارجية تنشر عند الدفع بصورة مستقلة.
- في إعدادات Actions ضع FIREBASE_PROJECT_ID بقيمة imi-indroid وGOOGLE_SERVICES_JSON بمحتوى ملف Android ضمن Secrets. ضع IMI_PREVIEW_API_BASE_URL وIMI_PRODUCTION_API_BASE_URL ضمن Variables. استخدم أصل HTTPS المملوك لك دون /api أو مسار إضافي.
- إجراء Firebase يستخدم بيئة firebase-production. لفحص القواعد فقط اكتب imi-indroid وCHECK. يتطلب النشر المقصود إعداد هوية موحّدة GCP_WORKLOAD_IDENTITY_PROVIDER وFIREBASE_DEPLOY_SERVICE_ACCOUNT وFIREBASE_PROJECT_ID ثم إدخال DEPLOY. ينشر قواعد Firestore وفهارسها فقط. لا ينشر الوظائف أو التخزين.
- لا تحدد publish_release إلا إذا أردت نشر إصدار موقّع على GitHub من main أو master. يلزم حينها إعداد أسرار التوقيع الخاصة بك كما في android-build.yml. لا تُستبدل مفاتيح توقيع تطبيق منشور.

## 4. اختر طريقة تشغيل الموقع

**Vercel** — اربط المستودع بمشروعك في [لوحة Vercel](https://vercel.com/dashboard) وحدّد web مجلدًا للجذر مع تضمين مصادر خارج المجلد لأن الموقع يستورد functions/src/shared. راجع web/scripts/vercel-ignore.sh الذي يقيد فروع البناء. استخدم main أو master للإصدار. انسخ حقول Firebase السابقة وCONTACTS_HMAC_SECRET إلى إعدادات البيئة الخاصة بالمشروع. اترك إعدادات المحاكيات والتخزين المحلي وCloudinary فارغة.

يتطلب الكود هوية خادم OIDC مرتبطة بمشروع Google عبر Workload Identity Federation. أدخل القيم الحقيقية من إعدادات الهوية ولا تخمّنها. تقييد العلاقة بمشروع Vercel وبيئته ومنح صلاحيات الخادم اللازمة خطوة على حساب المالك. لا تستخدم مفتاح JSON خاصًا. الحقول المطلوبة هي GCP_PROJECT_NUMBER وGCP_WORKLOAD_IDENTITY_POOL_ID وGCP_WORKLOAD_IDENTITY_POOL_PROVIDER_ID وFIREBASE_SERVICE_ACCOUNT_EMAIL. يتوقع الفحص بريد حساب خدمة Firebase Admin للمشروع imi-indroid. نجاح البناء وحده لا يثبت نجاح هذه الهوية.

**خادم تملكه بقرص دائم** — إذا أردت رفع الصور والفيديو والريلز من دون مزود تخزين مدفوع فاستخدم تعليمات IMI_SELF_HOSTED وIMI_MEDIA_DIR في README-AR.md مع هوية الخادم الخاصة بك. إعداد Vercel وحده لا يوفر المخزن المحلي الدائم لهذه النسخة. لا ترفع ملفات المستخدمين إلى GitHub. ما زال تطبيق Android يحتاج إلى دعم مسارات الوسائط المحلية الجديدة. قد تحتاج المكالمات بين شبكات مختلفة إلى خادم TURN تملكه.

## 5. التحقق النهائي

أعد تشغيل CHECK-IMI.cmd بعنوان الموقع الفعلي. يُمرّر العنوان داخل نافذة الفحص فقط. للبناء المحلي عيّن IMI_API_BASE_URL في خصائص Gradle الخاصة بالمستخدم أو متغير بيئة البناء. لا تعتمد على عنوان المعاينة القديم المضمّن في المشروع. أعد تشغيل Android Studio بعد تغيير البيئة. عند استخدام PowerShell يمكنك الفحص في نفس النافذة بعد ضبط المتغير.

```powershell
node scripts/handoff.mjs
```

[--] تعني أن الإعداد ناقص أو غير مطابق. لا تُرسل قيم الأسرار مع نتائج الفحص. جرّب /api/health و/api/v1/health على نطاقك ثم تسجيل حسابين وإرسال رسالة ومكالمة وتجربة الرفع إن فعّلت المخزن. الفحص المحلي لا يختبر الوصول الفعلي للحسابات. راجع QUALITY-AR.md لنطاق الاختبارات السابقة.
