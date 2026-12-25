buildscript {
    dependencies {
        // GeckoView needs a newer Kotlin than the Android plugin brings. Keep this at or above its version.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.21")
    }
}

plugins {
    // AGP 9 compiles Kotlin itself, so there is no separate Kotlin plugin.
    id("com.android.application") version "9.5.3" apply false
}
