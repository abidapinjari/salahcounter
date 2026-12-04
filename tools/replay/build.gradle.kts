import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlinJvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    // Pure Kotlin JVM replay harness depending ONLY on :shared:core-detection and :shared:core-prayer.
    implementation(project(":shared:core-detection"))
    implementation(project(":shared:core-prayer"))
    testImplementation(kotlin("test"))
}
