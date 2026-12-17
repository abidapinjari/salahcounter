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

tasks.register<JavaExec>("graph") {
    group = "verification"
    description = "Generates a standalone .action-graph.html + .trace.csv from one recorded CSV (-Pinput=... [-Pmode=...] [-Poutput=...])."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.namazcounter.replay.ActionGraphCli")
    workingDir = rootProject.projectDir
    doFirst {
        val input = project.findProperty("input")?.toString()?.trim().orEmpty()
        require(input.isNotEmpty()) {
            "Usage: ./gradlew :tools:replay:graph -Pinput=<path/to/recording.csv> [-Pmode=POCKET_TROUSER] [-Poutput=<out.html>]"
        }
        val cliArgs = mutableListOf("graph", input)
        val mode = project.findProperty("mode")?.toString()?.trim().orEmpty()
        if (mode.isNotEmpty()) {
            cliArgs += listOf("--mode", mode)
        }
        val output = project.findProperty("output")?.toString()?.trim().orEmpty()
        if (output.isNotEmpty()) {
            cliArgs += listOf("--output", output)
        }
        args = cliArgs
    }
}

tasks.register<JavaExec>("graphAll") {
    group = "verification"
    description = "Generates standalone Action Graphs + index.html for every CSV under recordings/ (skips cleanly if absent)."
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.namazcounter.replay.ActionGraphCli")
    workingDir = rootProject.projectDir
    doFirst {
        val recDir = project.findProperty("recordingsDir")?.toString()?.trim().takeIf { !it.isNullOrEmpty() } ?: "recordings"
        val outDir = project.findProperty("outputDir")?.toString()?.trim().takeIf { !it.isNullOrEmpty() }
            ?: rootProject.layout.buildDirectory.dir("action-graphs").get().asFile.absolutePath
        args = listOf("graphAll", recDir, outDir)
    }
}
