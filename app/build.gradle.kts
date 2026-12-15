plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.androidx.baselineprofile)
    id("com.github.triplet.play")
}

import com.android.build.api.artifact.SingleArtifact
import java.io.FileInputStream
import java.util.Properties
import javax.inject.Inject

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties()
if (keystorePropertiesFile.exists()) {
    keystoreProperties.load(FileInputStream(keystorePropertiesFile))
}

abstract class MergeRoomTestAssets : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val originalAssets: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val schemas: DirectoryProperty

    @get:OutputDirectory
    abstract val testAssets: DirectoryProperty

    @get:Inject
    abstract val fileSystemOperations: FileSystemOperations

    @TaskAction
    fun mergeAssets() {
        fileSystemOperations.sync {
            from(originalAssets, schemas)
            into(testAssets)
        }
    }
}

android {
    namespace = "com.chiraglabs.meru"
    compileSdk = 36

    defaultConfig {
        // Meru's Play Store ID from its first release. Google Play never lets it change.
        applicationId = "com.chiraglabs.sadhana"
        // Android 12 and up only (17 Nov 2026): older phones keep the version they have.
        minSdk = 31
        targetSdk = 36
        versionCode = 26
        versionName = "0.7.0"
        // The dev app's own tools (Meru's test clock and trace), debuggable or not.
        buildConfigField("boolean", "DEV", "false")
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
            // Installs beside the Play build as the dev app, so testing never touches real data.
            applicationIdSuffix = ".dev"
            versionNameSuffix = "-dev"
            buildConfigField("boolean", "DEV", "true")
            // -PdevFast: the dev app at the speed of a Play build, to judge motion. A debuggable
            // app runs much of Compose in the interpreter. run-as and the debugger don't work in it.
            if (project.hasProperty("devFast")) isDebuggable = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            // Your own key in keystore.properties; without one the release build is left unsigned.
            if (keystorePropertiesFile.exists()) signingConfig = signingConfigs.getByName("release")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        disable += "InvalidFragmentVersionForActivityResult"
        checkReleaseBuilds = false
        abortOnError = false
    }
}

androidComponents {
    // Room's migration helper reads Android assets. Add the exported schemas to
    // each unit-test APK so Robolectric can run the same migrations on both variants.
    onVariants { variant ->
        val unitTest = variant.unitTest ?: return@onVariants
        val testVariantName = variant.name.replaceFirstChar { it.uppercaseChar() }
        val mergeAssets = tasks.register<MergeRoomTestAssets>("merge${testVariantName}RoomTestAssets") {
            schemas.set(layout.projectDirectory.dir("schemas"))
        }
        unitTest.artifacts.use(mergeAssets)
            .wiredWithDirectories(MergeRoomTestAssets::originalAssets, MergeRoomTestAssets::testAssets)
            .toTransform(SingleArtifact.ASSETS)
    }

    // The baselineprofile plugin's nonMinifiedRelease / benchmarkRelease builds
    // install as their own app (".bench"), debug-signed, never over the Play app.
    // finalizeDsl runs after the plugin copies release into them.
    finalizeDsl { android ->
        for (name in listOf("nonMinifiedRelease", "benchmarkRelease")) {
            android.buildTypes.findByName(name)?.apply {
                applicationIdSuffix = ".bench"
                signingConfig = android.signingConfigs.getByName("debug")
            }
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(platform(libs.compose.bom))
    implementation(libs.core.ktx)
    implementation(libs.activity.compose)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.extended)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation.compose)
    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)
    implementation(libs.datastore.preferences)
    implementation(libs.work.runtime.ktx)
    implementation(libs.coroutines.android)
    implementation(libs.play.app.update)
    // Lifts the androidx.fragment 1.1.0 the update library brings in (Play Console: outdated SDK).
    implementation(libs.fragment)
    // Installs the Baseline Profile on sideloaded builds and benchmark runs (Play does it from the APK).
    implementation(libs.profileinstaller)
    "baselineProfile"(project(":baselineprofile"))
    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.json)
    testImplementation(libs.room.testing)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    debugImplementation(libs.compose.ui.tooling)
}

baselineProfile {
    // Generated by `./gradlew :app:generateReleaseBaselineProfile` on a device or
    // emulator; kept in src/release/generated/baselineProfiles so builds never need one.
    automaticGenerationDuringBuild = false
    // The startup profile also orders startup classes first in the primary dex.
    dexLayoutOptimization = true
}

play {
    serviceAccountCredentials.set(rootProject.file("play-service-account.json"))
    // Uploads go to internal testing, then get promoted. "alpha" is the old closed test, which
    // tags anyone still enrolled in it as a beta tester on the store.
    track.set("internal")
    defaultToAppBundles.set(true)
}
