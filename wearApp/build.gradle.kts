import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    // AGP 9.1.1 built-in Kotlin — do NOT apply kotlin("android")
    alias(libs.plugins.androidApplication)
    alias(libs.plugins.composeCompiler)
}

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.isFile) {
        FileInputStream(keystorePropertiesFile).use { load(it) }
    }
}
val releaseStoreFilePath = keystoreProperties.getProperty("storeFile")?.takeIf { it.isNotBlank() }
    ?: System.getenv("NC_STORE_FILE")?.takeIf { it.isNotBlank() }
val releaseStorePassword = keystoreProperties.getProperty("storePassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("NC_STORE_PASSWORD")?.takeIf { it.isNotBlank() }
val releaseKeyAlias = keystoreProperties.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
    ?: System.getenv("NC_KEY_ALIAS")?.takeIf { it.isNotBlank() }
val releaseKeyPassword = keystoreProperties.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("NC_KEY_PASSWORD")?.takeIf { it.isNotBlank() }

val releaseStoreFile = releaseStoreFilePath?.let { path ->
    val raw = File(path)
    if (raw.isAbsolute) raw else rootProject.file(path)
}
val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.isFile &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

val internalBetaRecorder = providers.gradleProperty("wearInternalBetaRecorder").orNull == "true"

android {
    namespace = "com.namazcounter.wear"
    compileSdk = 36

    defaultConfig {
        // Must match phone applicationId for Wear Data Layer communication
        applicationId = "com.namazcounter"
        minSdk = 26
        targetSdk = 36
        // Distinct versionCode scheme for Wear OS Play Store track
        versionCode = 100002
        versionName = "1.0.0-wear"

        buildConfigField("boolean", "INTERNAL_BETA_RECORDER", internalBetaRecorder.toString())
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        localeFilters += listOf("en", "ar", "hi", "ur")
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
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            ndk {
                // Production Wear OS devices are ARM only; keep debug builds emulator-compatible
                abiFilters += listOf("arm64-v8a", "armeabi-v7a")
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        resources.excludes += setOf(
            "/META-INF/{AL2.0,LGPL2.1}",
            "/META-INF/androidx/**/LICENSE.txt",
            "/META-INF/*.txt",
            "/META-INF/*.version",
            "/META-INF/LICENSE*",
            "/META-INF/NOTICE*",
            "/META-INF/versions/**",
            "/META-INF/INDEX.LIST",
            "/META-INF/DEPENDENCIES",
            "/META-INF/*.kotlin_module",
            "DebugProbesKt.bin",
            "kotlin-tooling-metadata.json",
            "google/**/*.proto",
            "firebase-*.properties",
            "transport-*.properties",
            "core-common.properties",
            "play-services-*.properties",
            "**/*.kotlin_builtins",
        )
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = false
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    // Shared KMP core modules only (zero MediaPipe, zero CameraX, zero phone Material3)
    implementation(project(":shared:core-detection"))
    implementation(project(":shared:core-prayer"))
    implementation(project(":shared:core-data"))

    // Lean Wear OS Compose + OngoingActivity + Tiles (CallbackToFutureAdapter, zero Guava bloat) + Wear Data Layer SDK
    implementation(libs.wear.compose.foundation)
    implementation(libs.wear.compose.material)
    implementation(libs.androidx.wear)
    implementation(libs.androidx.wear.ongoing)
    implementation(libs.wear.tiles) {
        exclude(group = "com.google.guava", module = "guava")
    }
    implementation(libs.wear.protolayout) {
        exclude(group = "com.google.guava", module = "guava")
    }
    implementation(libs.wear.protolayout.material) {
        exclude(group = "com.google.guava", module = "guava")
    }
    implementation(libs.androidx.concurrent.futures)
    implementation(libs.play.services.wearable)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.kotlinx.serialization.json)

    testImplementation(kotlin("test-junit"))
}
