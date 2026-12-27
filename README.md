<div align="center">
<img width="1200" height="475" alt="GHBanner" src="https://ai.google.dev/static/site-assets/images/share-ais-513315318.png" />
</div>

# Run and deploy your AI Studio app

This contains everything you need to run your app locally.

View your app in AI Studio: https://ai.studio/apps/cae6251c-74ed-4bce-ad1c-ce40e6cc3825

## Run Locally

**Prerequisites:**  [Android Studio](https://developer.android.com/studio)


1. Open Android Studio
2. Select **Open** and choose the directory containing this project
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory and set `GEMINI_API_KEY` in that file to your Gemini API key (see `.env.example` for an example)
5. Place the Android Firebase client configuration for `com.walid.chat` in `app/google-services.json`. The debug build uses the standard local Android debug key when the project has no developer-supplied key.
6. Run the app on an emulator or physical device
7. If you have already published your app in AI Studio, please [request upload key reset](https://support.google.com/googleplay/android-developer/answer/9842756#zippy=%2Crequest-an-upload-key-reset) in Google Play Console.

## بناء نسخة IMI التجريبية مع Firebase Spark

استعمل Java 17 وAndroid SDK 35 وBuild Tools 36.0.0 مع Gradle 9.3.1 الموجود في إعدادات المشروع. احتفظ بملف Firebase ومفاتيح التوقيع خارج Git. اضبط متغير البيئة `IMI_API_BASE_URL` على عنوان HTTPS موثوق لخادم مشروعك حتى تعمل مسارات المكالمات. على Windows شغّل من مجلد المشروع في PowerShell بعد ضبط المتغير.

```powershell
java -cp .\gradle\wrapper\gradle-wrapper.jar org.gradle.wrapper.GradleWrapperMain --no-daemon --no-parallel "-Dorg.gradle.jvmargs=-Xmx1750m -XX:+UseSerialGC -Dfile.encoding=UTF-8" --max-workers=1 -PIMI_SPARK_REELS=true :app:verifyFirebaseConfig :app:assembleDebug :app:testDebugUnitTest
```

في Linux استخدم `./gradlew` متبوعًا بنفس الخيارات ابتداءً من `--no-daemon`. ينتج الملف `app/build/outputs/apk/debug/app-debug.apk`. يفكّ Gradle حزم الدروس من `app/academy-packs` أثناء البناء.

عند اختيار `IMI_SPARK_REELS=true` تُرفع مقاطع الريلز إلى Firestore على أجزاء، بحد أقصى 12 ميبيبايت لكل فيديو بعد المعالجة. تستهلك كل قطعة عمليات كتابة وقراءة من حصة المشروع. تأكد من تطابق قاعدة البيانات وقواعدها مع إعدادات التطبيق عند الاختبار على الهاتف. لا يغيّر أمر البناء الخادم أو قواعد Firebase المنشورة.
