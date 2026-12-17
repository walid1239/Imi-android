plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Apply Firebase resource processing only when the app-specific config is present.
// This keeps public CI builds possible without committing google-services.json.
if (file("google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
}


android {
    namespace = "com.walid.chat"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.walid.chat"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0.0"
    }

    val releaseSigningValues = listOf("IMI_KEYSTORE_PATH", "IMI_KEYSTORE_PASSWORD", "IMI_KEY_ALIAS", "IMI_KEY_PASSWORD")
        .associateWith { System.getenv(it) }
    val releaseSigningReady = releaseSigningValues.values.all { !it.isNullOrBlank() }

    signingConfigs {
        if (releaseSigningReady) {
            create("production") {
                storeFile = file(releaseSigningValues.getValue("IMI_KEYSTORE_PATH")!!)
                storePassword = releaseSigningValues.getValue("IMI_KEYSTORE_PASSWORD")
                keyAlias = releaseSigningValues.getValue("IMI_KEY_ALIAS")
                keyPassword = releaseSigningValues.getValue("IMI_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            if (releaseSigningReady) {
                signingConfig = signingConfigs.getByName("production")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures { compose = true }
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
    implementation("com.google.firebase:firebase-storage")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.9.0")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-ui:1.5.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
}