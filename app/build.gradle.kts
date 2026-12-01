plugins {
    alias(libs.plugins.androidApplication)
}

configurations.all {
    resolutionStrategy {
        force("androidx.graphics:graphics-path:1.0.1")
    }
}

android {
    namespace = "com.namazcounter"
    compileSdk = 36

    assetPacks += listOf(":pose_model")

    defaultConfig {
        applicationId = "com.namazcounter"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0.0"
    }

    signingConfigs {
        create("debugConfig") {
            storeFile = file("${rootDir}/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }

    buildTypes {
        debug {
            signingConfig = signingConfigs.getByName("debugConfig")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "${rootDir}/composeApp/proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets {
        getByName("main") {
            manifest.srcFile("${rootDir}/composeApp/src/androidMain/AndroidManifest.xml")
            res.srcDirs("${rootDir}/composeApp/src/androidMain/res")
            if (providers.gradleProperty("bundleModel").orNull == "true") {
                assets.srcDir("${rootDir}/pose_model/src/main/assets")
            }
        }
        getByName("debug") {
            assets.srcDir("${rootDir}/pose_model/src/main/assets")
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
        jniLibs {
            useLegacyPackaging = false
        }
    }
}

dependencies {
    implementation(project(":composeApp"))
}
