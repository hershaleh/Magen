plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "app.magen.lock"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.magen.lock"
        minSdk = 23
        targetSdk = 35
        // Grows with every CI run so updates always install over the previous build.
        // -PMAGEN_VERSION_CODE=<n> (or env MAGEN_VERSION_CODE) overrides the number, e.g. to rebuild an older version.
        versionCode = (project.findProperty("MAGEN_VERSION_CODE") as String?)?.toIntOrNull()
            ?: System.getenv("MAGEN_VERSION_CODE")?.toIntOrNull()
            ?: maxOf(2, System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 2)
        versionName = "1.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    // One fixed key for every build, so a new APK always installs over the old one and Magen Keeper
    // can recognise Magen by its signature. The key file sits next to settings.gradle.kts.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("magen-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // The shipped build must not be debuggable (no run-as / debugger access to the app's data).
            isDebuggable = false
            // The same fixed key as every earlier build, so the release installs over them and Keeper still recognises Magen.
            // That key is committed to the repository (see docs/audit-stage9-2.md); a private release key is a separate decision.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
    }
    testOptions {
        unitTests {
            // Robolectric (StoreTest) needs the merged resources and manifest.
            isIncludeAndroidResources = true
            // Pure-JVM tests: android.jar stubs return defaults instead of throwing if code touches them.
            isReturnDefaultValues = true
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.activity:activity-compose:1.9.2")
    implementation(platform("androidx.compose:compose-bom:2024.09.03"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.6")
    // Compose UI test APIs reference forceEnableAppTracing(); keep app/test variants consistent.
    implementation("androidx.tracing:tracing:1.2.0")
    // Local OCR (Apache-2.0). Hebrew and English data ship in assets/tessdata; nothing is downloaded.
    implementation("cz.adaptech.tesseract4android:tesseract4android:4.9.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.14.1")

    // Instrumented UI tests (run on an emulator in CI). They are not part of the app APK.
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.09.03"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    // Compose UI testing calls forceEnableAppTracing(), added in this tracing release.
    androidTestImplementation("androidx.tracing:tracing:1.2.0")
}
