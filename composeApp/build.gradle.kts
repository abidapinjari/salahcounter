import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
    alias(libs.plugins.composeMultiplatform)
    alias(libs.plugins.composeCompiler)
}

kotlin {
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    android {
        namespace = "com.namazcounter.shared"
        compileSdk = 36
        minSdk = 26

        androidResources {
            enable = true
        }

        withHostTest {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    listOf(iosX64(), iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.framework {
            baseName = "ComposeApp"
            isStatic = true
            export(project(":shared:core-detection"))
            export(project(":shared:core-prayer"))
            export(project(":shared:core-data"))
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(project(":shared:core-detection"))
            api(project(":shared:core-prayer"))
            api(project(":shared:core-data"))
            implementation(libs.compose.runtime)
            implementation(libs.compose.foundation)
            implementation(libs.compose.material3)
            implementation(libs.compose.ui)
            implementation(libs.kotlinx.coroutines.core)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.camerax.core)
            implementation(libs.camerax.camera2)
            implementation(libs.camerax.lifecycle)
            implementation(libs.camerax.view.get().toString()) {
                // PreviewView does not use AppCompat or CameraX VideoCapture; excluding cuts ~38 classes + ~100KB res
                exclude(group = "androidx.appcompat", module = "appcompat")
                exclude(group = "androidx.camera", module = "camera-video")
            }
            implementation(libs.mediapipe.tasks.vision)
            implementation(libs.play.services.wearable)
            implementation(libs.play.app.update.ktx)
            implementation(libs.play.review.ktx)
            implementation(libs.kotlinx.serialization.json)
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
