plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "app.magen.keeper"
    compileSdk = 35

    defaultConfig {
        applicationId = "app.magen.keeper"
        // transferOwnership() needs Android 9.
        minSdk = 28
        targetSdk = 34
        // -PMAGEN_VERSION_CODE=<n> (or env MAGEN_VERSION_CODE) overrides the number, e.g. to rebuild an older version.
        versionCode = (project.findProperty("MAGEN_VERSION_CODE") as String?)?.toIntOrNull()
            ?: System.getenv("MAGEN_VERSION_CODE")?.toIntOrNull()
            ?: maxOf(1, System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1)
        versionName = "1.0"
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
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

// Magen and Keeper must judge a PIN and a lockout the same way: the two pure helpers are compiled into Keeper
// from Magen's core instead of being copied.
val sharedCore = tasks.register<Copy>("sharedCore") {
    from(rootProject.file("app/src/main/java/app/magen/lock/core")) { include("Credential.kt", "Deadline.kt") }
    into(layout.buildDirectory.dir("generated/shared/app/magen/lock/core"))
}
android.sourceSets.getByName("main").java.srcDir(layout.buildDirectory.dir("generated/shared"))
tasks.named("preBuild") { dependsOn(sharedCore) }

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
}
