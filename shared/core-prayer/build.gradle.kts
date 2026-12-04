import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinMultiplatform)
    alias(libs.plugins.androidKotlinMultiplatformLibrary)
}

kotlin {
    android {
        namespace = "com.namazcounter.core.prayer"
        compileSdk = 36
        minSdk = 26

        withHostTest {}

        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    iosX64()
    iosArm64()
    iosSimulatorArm64()

    sourceSets {
        // Pure Kotlin stdlib ONLY + :shared:core-detection. NO coroutines, NO serialization, NO Compose.
        commonMain.dependencies {
            api(project(":shared:core-detection"))
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
    }
}
