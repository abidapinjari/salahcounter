import java.io.File
import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.androidApplication)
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

val bundleModelInApk = providers.gradleProperty("bundleModel").orNull == "true"
val prodAbiOnly = providers.gradleProperty("prodAbiOnly").orNull == "true"

val releaseStoreFile = releaseStoreFilePath?.let { path ->
    val raw = File(path)
    if (raw.isAbsolute) raw else rootProject.file(path)
}
val hasReleaseSigning = releaseStoreFile != null &&
    releaseStoreFile.isFile &&
    releaseStorePassword != null &&
    releaseKeyAlias != null &&
    releaseKeyPassword != null

android {
    namespace = "com.namazcounter"
    compileSdk = 36

    assetPacks += listOf(":pose_model")

    defaultConfig {
        applicationId = "com.namazcounter"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.0.0"
    }

    if (prodAbiOnly) {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "armeabi-v7a")
                isUniversalApk = false
            }
        }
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
            if (!prodAbiOnly) {
                ndk {
                    // Ship production ARM ABIs in release bundles/APKs while keeping debug emulator-compatible
                    abiFilters += listOf("arm64-v8a", "armeabi-v7a")
                }
            }
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "${rootDir}/composeApp/proguard-rules.pro",
            )
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            } else {
                logger.warn(
                    "WARNING: Release signing not configured (provide keystore.properties or " +
                        "NC_STORE_FILE, NC_STORE_PASSWORD, NC_KEY_ALIAS, NC_KEY_PASSWORD). " +
                        "Building unsigned release artifact."
                )
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("main") {
            if (bundleModelInApk) {
                assets.directories.add("${rootDir}/pose_model/src/main/assets")
            }
        }
        getByName("debug") {
            if (!bundleModelInApk) {
                assets.directories.add("${rootDir}/pose_model/src/main/assets")
            }
        }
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
            "app-update*.properties",
            "review*.properties",
            "**/*.kotlin_builtins",
        )
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
    implementation(libs.androidx.core.ktx)
}
