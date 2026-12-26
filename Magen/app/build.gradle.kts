plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Private release-signing data comes from the environment or the developer's own gradle.properties, never from Git.
fun signingValue(name: String): String? = (System.getenv(name) ?: (findProperty(name) as String?))?.takeIf { it.isNotBlank() }
val releaseSigningConfigured = listOf("MAGEN_KEYSTORE_FILE", "MAGEN_KEYSTORE_PASSWORD", "MAGEN_KEY_ALIAS", "MAGEN_KEY_PASSWORD").all { signingValue(it) != null }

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

    // Debug builds (tests, local development) use the public debug key that sits in this repository. It is NOT a secret
    // and an APK signed with it must never be distributed. Release builds are signed only with a private key that comes
    // from the environment (CI secrets) or from the developer's own gradle.properties, and never from a file in Git.
    signingConfigs {
        getByName("debug") {
            storeFile = rootProject.file("magen-debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        if (releaseSigningConfigured) {
            create("release") {
                storeFile = file(signingValue("MAGEN_KEYSTORE_FILE")!!)
                storePassword = signingValue("MAGEN_KEYSTORE_PASSWORD")
                keyAlias = signingValue("MAGEN_KEY_ALIAS")
                keyPassword = signingValue("MAGEN_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            // The shipped build must not be debuggable (no run-as / debugger access to the app's data).
            isDebuggable = false
            // Null when no private key is configured; packaging a release then fails loudly (see below) instead of
            // silently falling back to the exposed debug key.
            signingConfig = signingConfigs.findByName("release")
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

// ---- release signing: never fall back to the public debug key ------------------------------------------------------
gradle.taskGraph.whenReady {
    val packagesRelease = allTasks.any { it.project == project && it.name in setOf("packageRelease", "bundleRelease", "assembleRelease") }
    if (packagesRelease && !releaseSigningConfigured) {
        throw GradleException(
            "Release signing is not configured. Set MAGEN_KEYSTORE_FILE, MAGEN_KEYSTORE_PASSWORD, MAGEN_KEY_ALIAS and " +
                "MAGEN_KEY_PASSWORD (environment variables or ~/.gradle/gradle.properties). " +
                "Magen never signs a release with the public debug key. See docs/signing.md.",
        )
    }
}
