plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

import java.io.FileInputStream
import java.util.Properties

// The separate Meru Live app, published as an APK on GitHub. All of Meru Live is in live/;
// this adds the launcher, the self-updater and the permission for Meru's voice door.
// Signed with the key whose certificate Meru trusts (app/src/main/res/values/voice_certs.xml).
val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

android {
    namespace = "com.chiraglabs.meru.liveapp"
    compileSdk = 36

    defaultConfig {
        // Unchanged since 0.1.0, so every install updates in place.
        applicationId = "com.chiraglabs.meru.live"
        minSdk = 31
        targetSdk = 36
        versionCode = 6
        versionName = "0.1.5"
    }

    signingConfigs {
        create("release") {
            if (keystorePropertiesFile.exists()) {
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
                storeFile = rootProject.file(keystoreProperties.getProperty("storeFile", "meru-release-key.jks"))
                storePassword = keystoreProperties.getProperty("storePassword")
            }
        }
    }

    buildTypes {
        debug {
            // Pairs with Meru's dev app: both carry the debug key, so the voice door opens.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
        }
        // Release-speed audio and UI on the debug key, so it still pairs with Meru's dev app.
        create("fast") {
            initWith(getByName("debug"))
            isDebuggable = false
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "debug"
        }
        release {
            isMinifyEnabled = false
            if (keystorePropertiesFile.exists()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }
}

kotlin {
    compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) }
}

dependencies {
    implementation(project(":live"))
}
