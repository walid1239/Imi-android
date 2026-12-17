# ملاحظات البناء على GitHub (مجلد `app/`)

هذا المستند يوضّح متطلبات بناء وحدة Android (`app/`) في بيئة CI / GitHub Actions بأمان ودون أي مفاتيح أو أسرار داخل الكود.

## 1) متطلبات بيئة البناء
- **JDK:** Java 17 (Temurin 17).
- **Android SDK:** `compileSdk = 35`، `targetSdk = 35`، `minSdk = 26` (`platforms;android-35`, `build-tools;35.0.0`, `platform-tools`).
- **Gradle:** مسار العمل في GitHub (`.github/workflows/android-build.yml`) يثبّت **Gradle 8.9** ويستخدم `gradle --no-daemon`؛ علماً أن ملف المظروف في الجذر (`gradle/wrapper/gradle-wrapper.properties`) مضبوط حالياً على **Gradle 9.3.1** (كلاهما يعمل مع AGP 8.7.3 وKotlin 2.0.21).

## 2) عنوان الخادم (`IMI_API_BASE_URL`)
- يقرأ `app/build.gradle.kts` المتغير من خاصية Gradle `-PIMI_API_BASE_URL=...` أو من متغير البيئة `IMI_API_BASE_URL`، ويحقنه في `BuildConfig.IMI_API_BASE_URL`.
- عند عدم تمريره، تكون قيمته الافتراضية سلسلة فارغة `""` دون أي قيمة سرية.
- مثال تشغيل الاختبارات وبناء Debug:
  ```bash
  gradle --no-daemon -PIMI_API_BASE_URL=https://imi-api-preview.vercel.app testDebugUnitTest assembleDebug
  ```

## 3) إعداد Firebase (`GOOGLE_SERVICES_JSON_BASE64`) والعمل بدونه
- ملف `app/google-services.json` **مُستبعد من التتبع** في `.gitignore` و`app/.gitignore` وممنوع رفعه إلى GitHub.
- في GitHub Actions، يضيف مالك المستودع سرّ **`GOOGLE_SERVICES_JSON_BASE64`** (الذي يحتوي على ملف `google-services.json` الخاص بمشروعه مرمّزاً بصيغة Base64) إلى جانب `FIREBASE_PROJECT_ID` (أو سرّ `GOOGLE_SERVICES_JSON`)، وتقوم بيئة البناء بفك ترميزه مؤقتاً إلى `app/google-services.json` أثناء التشغيل فقط.
- **عند غياب `app/google-services.json`:**
  - يتحقّق `app/build.gradle.kts` من وجود الملف؛ وفي حال عدم وجوده لا يطبّق إضافة `com.google.gms.google-services` ويحقن `default_web_client_id` وهمياً غير قابل للاستخدام الفعلي حتى يكتمل البناء وتنجح اختبارات الوحدة.
  - يقلع التطبيق بأمان دون انهيار (`FirebaseBootstrap`) ويعرض رسالة عربية صادقة بأن إعدادات Firebase غير متوفرة.
  - **تحذير:** عند البناء بدون `google-services.json` يجب اعتبار المخرج **للاختبار والتحقق البرمجي فقط**، ولا يجوز نشر أي APK ناتج عنه للمستخدمين.

## 4) توقيع نسخة الإصدار (`release`)
- يعتمد `signingConfigs.release` في `app/build.gradle.kts` حصرياً على متغيرات البيئة التالية دون أي قيم افتراضية:
  - `IMI_KEYSTORE_PATH`
  - `IMI_KEYSTORE_PASSWORD`
  - `IMI_KEY_ALIAS`
  - `IMI_KEY_PASSWORD`
- إن لم تُمرَّر هذه المتغيرات تُبنى حزمة `release` دون توقيع خاص، وإن مُرِّر بعضها دون البقية يفشل البناء صراحةً.

## 5) تبعيات `app/` ومطابقتها مع `gradle/libs.versions.toml` وإضافات الجذر
- **ملاحظة حاسمة:** ملف `app/build.gradle.kts` **لا يعتمد على أي alias من `gradle/libs.versions.toml` (`0` مراجع `libs.*`)**؛ جميع الإضافات والمكتبات مكتوبة بالصيغة الصريحة داخل `app/build.gradle.kts` و`build.gradle.kts` في الجذر.
- ملف `gradle/libs.versions.toml` الموجود في بيئة AI Studio (والذي يذكر `agp = "9.1.1"` و`kotlin = "2.4.21"` و`googleServices = "4.5.0"`) **غير مستخدم** في البناء الفعلي لـ `app/`.

### أ) الإضافات المطلوبة في `build.gradle.kts` (الجذر) والمفعّلة في `app/build.gradle.kts`
- `com.android.application` : `8.7.3`
- `org.jetbrains.kotlin.android` : `2.0.21`
- `org.jetbrains.kotlin.plugin.compose` : `2.0.21`
- `com.google.gms.google-services` : `4.4.2` *(تُطبَّق شرطياً في `app/build.gradle.kts` فقط عند وجود `app/google-services.json`)*

### ب) إعدادات SDK والمستودعات
- `compileSdk = 35`، `targetSdk = 35`، `minSdk = 26`، `applicationId = "com.walid.chat"`، `JavaVersion.VERSION_17` (`jvmTarget = "17"`).
- مستودعات `settings.gradle.kts`: `google()` و`mavenCentral()` (مع مرايا Maven Central).

### ج) القائمة الكاملة للمكتبات وإصداراتها الصريحة في `app/build.gradle.kts` (دون aliases)
- **Compose & AndroidX UI:**
  - `androidx.compose:compose-bom:2024.12.01` (`ui`, `ui-tooling-preview`, `material3`, `material-icons-extended`, `debugImplementation: ui-tooling`, `ui-test-manifest`, `test/androidTest: ui-test-junit4`)
  - `androidx.activity:activity-compose:1.10.0`
  - `androidx.navigation:navigation-compose:2.8.5`
  - `androidx.lifecycle:lifecycle-runtime-compose:2.8.7`
  - `androidx.lifecycle:lifecycle-runtime-ktx:2.8.7`
  - `androidx.work:work-runtime-ktx:2.10.0`
- **Firebase & Google Sign-In:**
  - `com.google.firebase:firebase-bom:33.7.0` (`firebase-auth`, `firebase-firestore`, `firebase-messaging`)
  - `androidx.credentials:credentials:1.3.0`
  - `androidx.credentials:credentials-play-services-auth:1.3.0`
  - `com.google.android.libraries.identity.googleid:googleid:1.1.1`
- **WebRTC والشبكة والوسائط:**
  - `io.getstream:stream-webrtc-android:1.3.8` *(غير مدرجة في `libs.versions.toml`)*
  - `com.squareup.okhttp3:okhttp:4.12.0`
  - `com.google.code.gson:gson:2.11.0`
  - `org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0`
  - `androidx.media3:media3-exoplayer:1.5.1`
  - `androidx.media3:media3-ui:1.5.1`
  - `io.coil-kt:coil-compose:2.7.0`
- **الاختبارات (`testImplementation` / `androidTestImplementation`):**
  - `junit:junit:4.13.2`
  - `org.robolectric:robolectric:4.14.1`
  - `androidx.test:core:1.6.1`
  - `androidx.test.ext:junit:1.2.1`
  - `androidx.test:runner:1.6.2`

