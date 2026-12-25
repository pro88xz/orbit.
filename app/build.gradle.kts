plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.orbit.social"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.orbit.social"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0"
        // Temporary: phones are 64-bit ARM, and ML Kit's native OCR library is ~40 MB across four chip types.
        ndk { abiFilters += "arm64-v8a" }
        buildConfigField("String", "SUPABASE_URL", "\"https://yfdofrwksaimftitgzkb.supabase.co\"")
        buildConfigField("String", "SUPABASE_KEY", "\"sb_publishable_3ybPQc9t92-aZ62AX3x9FQ_keEme1TP\"")
        // The "Web application" OAuth client ID from Google Cloud. A public identifier, not a secret.
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"968113140337-8l8hh9sgmnj5od6lahm2umlt6m7085qc.apps.googleusercontent.com\"")
    }

    // TEMPORARY placeholder signing key (committed on purpose, NOT secret). Used only when production
    // secrets are absent, so debug and pull-request builds still install. Never commit a real keystore.
    val productionStore = sequenceOf(
        System.getenv("ORBIT_KEYSTORE_PATH"),
        "orbit-release.keystore"
    ).mapNotNull { it?.takeIf(String::isNotBlank) }.map { file(it) }.firstOrNull { it.isFile }
    val productionPassword = System.getenv("ORBIT_KEYSTORE_PASSWORD").orEmpty()
    val productionAlias = System.getenv("ORBIT_KEY_ALIAS").orEmpty()
    val productionKeyPassword = System.getenv("ORBIT_KEY_PASSWORD").orEmpty()
    val useProductionKey = productionStore != null &&
        productionPassword.isNotBlank() && productionAlias.isNotBlank() && productionKeyPassword.isNotBlank()

    signingConfigs {
        create("temp") {
            storeFile = file("orbit-temp.keystore")
            storeType = "pkcs12"
            storePassword = "orbit-temp"
            keyAlias = "orbit-temp"
            keyPassword = "orbit-temp"
        }
        if (useProductionKey) {
            create("release") {
                storeFile = productionStore
                storePassword = productionPassword
                keyAlias = productionAlias
                keyPassword = productionKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("temp")
        }
        release {
            signingConfig = signingConfigs.getByName(if (useProductionKey) "release" else "temp")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    implementation("androidx.camera:camera-core:1.4.1")
    implementation("androidx.camera:camera-camera2:1.4.1")
    implementation("androidx.camera:camera-lifecycle:1.4.1")
    implementation("androidx.camera:camera-view:1.4.1")
    implementation("androidx.camera:camera-video:1.4.1")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-datasource:1.5.0")
    implementation("androidx.media3:media3-database:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    // On-device text recognition, used to refuse videos that carry another app's watermark.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
