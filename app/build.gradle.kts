plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "local.dgg.app"
    compileSdk { version = release(37) { minorApiLevel = 2 } }

    defaultConfig {
        applicationId = "local.dgg.app"
        minSdk = 30
        targetSdk = 35
        versionCode = 20
        versionName = "1.15"
    }
    buildTypes {
        getByName("debug") {
            // Test builds can be looked into from a computer. The normal app can't.
            isDebuggable = project.hasProperty("demo")
            // Leaves out everything that is never used.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
    buildFeatures { compose = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

// Made-up chat events for testing: add -Pdemo to the build command. Never in the normal app.
if (project.hasProperty("demo")) {
    android.sourceSets.getByName("debug") {
        kotlin.directories.add("src/demo/java")
        manifest.srcFile("src/demo/AndroidManifest.xml")
    }
}

dependencies {
    // Android's own toolkit for native screens.
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.13.1")

    // For talking to pages in Android's own browser engine.
    implementation("androidx.webkit:webkit:1.18.0")
}
