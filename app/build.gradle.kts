plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val releaseStorePath = System.getenv("ORBIT_KEYSTORE_FILE")?.trim().orEmpty()
val releaseStorePassword = System.getenv("ORBIT_KEYSTORE_PASSWORD").orEmpty()
val releaseKeyAlias = System.getenv("ORBIT_KEY_ALIAS").orEmpty()
val releaseKeyPassword = System.getenv("ORBIT_KEY_PASSWORD").orEmpty()
val releaseStoreFile = releaseStorePath.takeIf { it.isNotBlank() }?.let { file(it) }
val hasReleaseSigning =
    releaseStoreFile != null &&
        releaseStoreFile.isFile &&
        releaseStorePassword.isNotBlank() &&
        releaseKeyAlias.isNotBlank() &&
        releaseKeyPassword.isNotBlank()

fun isReleasePackagingTask(raw: String): Boolean {
    val name = raw.substringAfterLast(':')
    return name.equals("assembleRelease", ignoreCase = true) ||
        name.equals("bundleRelease", ignoreCase = true) ||
        name.equals("packageRelease", ignoreCase = true) ||
        name.equals("assemble", ignoreCase = true) ||
        name.equals("bundle", ignoreCase = true) ||
        name.equals("build", ignoreCase = true)
}

fun missingReleaseSigningMessage(): String =
    "Release signing requires ORBIT_KEYSTORE_FILE pointing to an existing keystore, " +
        "plus non-blank ORBIT_KEYSTORE_PASSWORD, ORBIT_KEY_ALIAS, and ORBIT_KEY_PASSWORD."

android {
    namespace = "com.devbangs.orbit"
    // Android 17. It ignores locked rotation and fixed sizes on tablets and foldables, so every screen has to fit any window.
    compileSdk = 37

    defaultConfig {
        applicationId = "com.devbangs.orbit"
        minSdk = 24
        targetSdk = 37
        // Google Play takes every number once, and only a higher one after it. The pipeline gives its own build number.
        versionCode = (project.findProperty("orbit.number") as String?)?.toInt() ?: 1
        versionName = "0.1.0"
        // Temporary: phones are 64-bit ARM, and ML Kit's native OCR library is ~40 MB across four chip types.
        ndk {
            abiFilters += "arm64-v8a"
            // For running the device tests on a computer: gradle connectedDebugAndroidTest -Porbit.emulator
            if (project.hasProperty("orbit.emulator")) abiFilters += "x86_64"
        }
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // Orbit is in English. Its libraries bring their words in 80 more languages.
        resourceConfigurations += "en"
        // -Porbit.server points a debug build at the services on this computer, for LiveOnDeviceTest. Never a release.
        val server = project.findProperty("orbit.server")?.toString()?.takeIf { gradle.startParameter.taskNames.none(::isReleasePackagingTask) }
        buildConfigField("String", "SUPABASE_URL", "\"${server ?: "https://yfdofrwksaimftitgzkb.supabase.co"}\"")
        // Which build this is, for people to read. The pipeline fills it in, and a build made by hand has none.
        buildConfigField("String", "BUILD", "\"${(project.findProperty("orbit.build") as String?).orEmpty()}\"")
        buildConfigField("String", "SUPABASE_KEY", "\"sb_publishable_3ybPQc9t92-aZ62AX3x9FQ_keEme1TP\"")
        // The "Web application" OAuth client ID from Google Cloud. A public identifier, not a secret.
        buildConfigField("String", "GOOGLE_CLIENT_ID", "\"968113140337-8l8hh9sgmnj5od6lahm2umlt6m7085qc.apps.googleusercontent.com\"")
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseStoreFile
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        // Android never compiles an app that can be debugged, which makes it many times slower than the one people get.
        debug { if (project.hasProperty("orbit.emulator")) isDebuggable = false }
        release {
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }

    // People download Orbit as a file, often on mobile data. Packing the native libraries takes 13 MB off it.
    packaging { jniLibs { useLegacyPackaging = true } }

    // Services on this computer have no certificate.
    if (project.hasProperty("orbit.server")) sourceSets.getByName("debug").manifest.srcFile("src/androidTest/LocalServerManifest.xml")

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // Screens are drawn on the computer at phone, foldable and tablet sizes. See ScreenSizesTest.
    testOptions { unitTests { isIncludeAndroidResources = true } }

    // MediaPipe maps these models from the APK. Compressed assets cannot be mapped.
    androidResources { noCompress += listOf("tflite", "task") }
}

kotlin { compilerOptions { jvmTarget = org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17 } }

if (gradle.startParameter.taskNames.any(::isReleasePackagingTask) && !hasReleaseSigning) {
    throw GradleException(missingReleaseSigningMessage())
}

gradle.taskGraph.whenReady {
    val needsReleaseSigning = allTasks.any { task ->
        val name = task.name
        name.equals("assembleRelease", ignoreCase = true) ||
            name.equals("bundleRelease", ignoreCase = true) ||
            name.equals("packageRelease", ignoreCase = true) ||
            name.equals("signReleaseBundle", ignoreCase = true)
    }
    if (needsReleaseSigning && !hasReleaseSigning) {
        throw GradleException(missingReleaseSigningMessage())
    }
}

dependencies {
    implementation("androidx.camera:camera-core:1.5.3")
    implementation("androidx.camera:camera-camera2:1.5.3")
    implementation("androidx.camera:camera-lifecycle:1.5.3")
    implementation("androidx.camera:camera-view:1.5.3")
    implementation("androidx.camera:camera-video:1.5.3")
    // The phone maker's own night mode, where it is shared with other apps.
    implementation("androidx.camera:camera-extensions:1.5.3")
    // Face landmarks and a person mask for the camera looks. Models sit in assets.
    implementation("com.google.mediapipe:tasks-vision:0.10.29")
    // Phone alerts. Only the messaging part: no analytics and no advertising id.
    implementation("com.google.firebase:firebase-messaging:24.1.0")
    implementation(platform("androidx.compose:compose-bom:2026.09.00"))
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-splashscreen:1.2.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    // Where a foldable is folded, and how. Window size comes from Compose.
    implementation("androidx.window:window:1.5.1")
    implementation("androidx.media3:media3-exoplayer:1.5.0")
    implementation("androidx.media3:media3-datasource:1.5.0")
    implementation("androidx.media3:media3-database:1.5.0")
    implementation("androidx.media3:media3-ui:1.5.0")
    // The editor: colour, words and trimming, turned into one file on the phone.
    implementation("androidx.media3:media3-transformer:1.5.0")
    implementation("androidx.media3:media3-effect:1.5.0")
    // On-device text recognition, used to refuse videos that carry another app's watermark.
    implementation("com.google.mlkit:text-recognition:16.0.1")
    implementation("androidx.credentials:credentials:1.3.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.3.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")
    debugImplementation("androidx.compose.ui:ui-tooling")
    testImplementation("junit:junit:4.13.2")
    // Runs hours of a live in a moment, to count what a phone asks for.
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    testImplementation("org.json:json:20240303")
    // Live streaming. 2.23.1 is the last widely compatible line with Kotlin 2.0 / compileSdk 35.
    implementation("io.livekit:livekit-android:2.23.1")
    // Runs the live camera through CameraX, the only way to reach the flash while streaming.
    implementation("io.livekit:livekit-android-camerax:2.23.1")

    // Draws the real screens on this computer, at the size of a phone, a foldable and a tablet. See ScreenSizesTest.
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation(platform("androidx.compose:compose-bom:2026.09.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.robolectric:robolectric:4.18.1")
    // Android 17 needs this one. It wins over the older one above.
    androidTestImplementation("androidx.test:runner:1.7.0")
}
