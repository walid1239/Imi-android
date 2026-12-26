plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.google.devtools.ksp)
}

// Strict Firebase configuration validation:
// - Release builds and `-PIMI_REQUIRE_FIREBASE=true` builds MUST provide a genuine
//   `app/google-services.json` matching project_id `imi-indroid` and package `com.walid.chat`.
// - Dummy placeholder config is permitted ONLY for local debug/unit-test preview builds
//   when no `google-services.json` exists, and emits an explicit warning.
val googleServicesFile = file("google-services.json")
val requireFirebaseProp = providers.gradleProperty("IMI_REQUIRE_FIREBASE")
    .orElse(providers.environmentVariable("IMI_REQUIRE_FIREBASE"))
    .orNull
    ?.equals("true", ignoreCase = true) == true
val requestedTasks = gradle.startParameter.taskNames.map { it.lowercase() }
val isReleaseBuildRequested = requestedTasks.any {
    it.contains("release") || it.contains("verifyfirebaseconfig")
}

fun validateGoogleServicesJson(file: java.io.File): String? {
    if (!file.exists()) return "Missing app/google-services.json"
    val raw = file.readText()
    val projectId = Regex("\"project_id\"\\s*:\\s*\"([^\"]+)\"").find(raw)?.groupValues?.getOrNull(1)
    if (projectId != "imi-indroid") {
        return "google-services.json project_id is '${projectId ?: "missing"}', expected 'imi-indroid'."
    }
    val packages = Regex("\"package_name\"\\s*:\\s*\"([^\"]+)\"")
        .findAll(raw)
        .map { it.groupValues[1] }
        .toSet()
    if ("com.walid.chat" !in packages) {
        return "google-services.json does not include package_name 'com.walid.chat' (found: $packages)."
    }
    return null
}

val firebaseConfigError = validateGoogleServicesJson(googleServicesFile)
if (firebaseConfigError == null) {
    apply(plugin = "com.google.gms.google-services")
} else if (isReleaseBuildRequested || requireFirebaseProp) {
    throw GradleException(
        "[IMI FIREBASE CONFIG ERROR] $firebaseConfigError " +
            "Production/distributable builds require the real google-services.json for project 'imi-indroid' " +
            "and package 'com.walid.chat'."
    )
} else {
    logger.warn(
        "[IMI PREVIEW WARNING] $firebaseConfigError " +
            "Using placeholder default_web_client_id for local debug/unit-test build ONLY. " +
            "This binary CANNOT connect to Firebase project 'imi-indroid' or receive FCM notifications."
    )
    android.defaultConfig.resValue(
        "string",
        "default_web_client_id",
        "preview-dummy.apps.googleusercontent.com"
    )
}

tasks.register("verifyFirebaseConfig") {
    group = "verification"
    description = "Verifies app/google-services.json targets imi-indroid and com.walid.chat."
    doLast {
        val err = validateGoogleServicesJson(googleServicesFile)
        if (err != null) {
            throw GradleException("[IMI FIREBASE CONFIG ERROR] $err")
        }
        println("Firebase config verified: project_id=imi-indroid, package_name=com.walid.chat")
    }
}


android {
    namespace = "com.walid.chat"
    compileSdk = 35

    val releaseStoreFile = providers.environmentVariable("IMI_KEYSTORE_PATH").orNull
    val releaseStorePassword = providers.environmentVariable("IMI_KEYSTORE_PASSWORD").orNull
    val releaseKeyAlias = providers.environmentVariable("IMI_KEY_ALIAS").orNull
    val releaseKeyPassword = providers.environmentVariable("IMI_KEY_PASSWORD").orNull

    val hasAnyReleaseSigningValue = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .any { !it.isNullOrBlank() }
    val hasCompleteReleaseSigning = listOf(releaseStoreFile, releaseStorePassword, releaseKeyAlias, releaseKeyPassword)
        .all { !it.isNullOrBlank() }

    check(!hasAnyReleaseSigningValue || hasCompleteReleaseSigning) {
        "Set all IMI_KEYSTORE_PATH, IMI_KEYSTORE_PASSWORD, IMI_KEY_ALIAS and IMI_KEY_PASSWORD values together."
    }

    val providedApiBaseUrl = providers.gradleProperty("IMI_API_BASE_URL")
        .orElse(providers.environmentVariable("IMI_API_BASE_URL"))
        .orNull
        ?.trim()
        .orEmpty()
    if (isReleaseBuildRequested) {
        if (providedApiBaseUrl.isBlank()) {
            throw GradleException(
                "[IMI API CONFIG ERROR] Release builds require an explicit HTTPS IMI_API_BASE_URL " +
                    "(e.g., -PIMI_API_BASE_URL=https://api.example.com). Silent fallback to a preview URL is forbidden."
            )
        }
        val lowerUrl = providedApiBaseUrl.lowercase()
        if (!lowerUrl.startsWith("https://") || lowerUrl.contains("preview.vercel.app")) {
            throw GradleException(
                "[IMI API CONFIG ERROR] Invalid release IMI_API_BASE_URL '$providedApiBaseUrl'. " +
                    "Must be an explicit production HTTPS endpoint (not a preview URL)."
            )
        }
    } else if (providedApiBaseUrl.isBlank()) {
        logger.warn(
            "[IMI DEBUG WARNING] IMI_API_BASE_URL is unset; API-backed features (Cloudinary Reels upload, TURN credentials) " +
                "will report unavailable until configured."
        )
    }
    val imiApiBaseUrl = providedApiBaseUrl

    signingConfigs {
        if (hasCompleteReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFile!!)
                storePassword = releaseStorePassword!!
                keyAlias = releaseKeyAlias!!
                keyPassword = releaseKeyPassword!!
            }
        }
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        getByName("release") {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasCompleteReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        getByName("debug") {
            // Preserve a developer-provided debug key; otherwise AGP creates its normal debug key.
            if (rootProject.file("debug.keystore").isFile) {
                signingConfig = signingConfigs.getByName("debugConfig")
            }
        }
    }

    defaultConfig {
        buildConfigField("String", "IMI_API_BASE_URL", "\"${imiApiBaseUrl}\"")
        val sparkReels = providers.gradleProperty("IMI_SPARK_REELS").orNull?.toBooleanStrict() ?: false
        buildConfigField("boolean", "IMI_SPARK_REELS", sparkReels.toString())
        applicationId = "com.walid.chat"
        minSdk = 26
        targetSdk = 35
        versionCode = 2
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation(platform("com.google.firebase:firebase-bom:33.7.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")
    implementation("com.google.firebase:firebase-appcheck-playintegrity")
    implementation("com.google.firebase:firebase-appcheck-debug")
    implementation("io.getstream:stream-webrtc-android:1.3.8")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    // Google Identity library for real Google Sign-In via Jetpack Credential Manager.
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    // OkHttp powers authenticated requests to the same-origin IMI API.
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    implementation("androidx.media3:media3-transformer:1.5.1")
    implementation("androidx.media3:media3-muxer:1.5.1")
    implementation("androidx.media3:media3-effect:1.5.1")
    implementation("androidx.media3:media3-datasource:1.5.1")
    implementation("androidx.media3:media3-database:1.5.1")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("androidx.room:room-runtime:2.7.0")
    implementation("androidx.room:room-ktx:2.7.0")
    implementation("androidx.room:room-paging:2.7.0")
    implementation("androidx.paging:paging-runtime-ktx:3.3.5")
    implementation("androidx.paging:paging-compose:3.3.5")
    ksp("androidx.room:room-compiler:2.7.0")
    implementation("com.googlecode.libphonenumber:libphonenumber:8.13.52")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    testImplementation("androidx.room:room-testing:2.7.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core:1.6.1")
    testImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
// In source checkouts, expand the offline lesson packs only at build time.
val academyPacks = fileTree("academy-packs") { include("*.zip") }
if (!file("src/main/assets/academy/pdf-v3").exists() && !academyPacks.isEmpty) {
    val unpackAcademy by tasks.registering(Sync::class) {
        from(academyPacks.files.sorted().map { zipTree(it) })
        include("academy/pdf-v3/**/*.pdf")
        duplicatesStrategy = DuplicatesStrategy.FAIL
        into(layout.buildDirectory.dir("generated/academy-assets"))
    }
    android.sourceSets.getByName("main").assets.srcDir(layout.buildDirectory.dir("generated/academy-assets").get().asFile)
    tasks.named("preBuild").configure { dependsOn(unpackAcademy) }
}
