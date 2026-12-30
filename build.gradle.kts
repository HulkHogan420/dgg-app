buildscript {
    dependencies {
        // A newer Kotlin than the Android plugin brings. Both lines need the same version.
        classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21")
        classpath("org.jetbrains.kotlin:compose-compiler-gradle-plugin:2.4.21")
    }
}

plugins {
    // AGP 9 compiles Kotlin itself, so there is no separate Kotlin plugin.
    id("com.android.application") version "9.5.3" apply false
}
