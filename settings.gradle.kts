rootProject.name = "NamazCounter"

pluginManagement {
    repositories {
        google()
        mavenCentral()
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

include(":app")
include(":composeApp")
include(":pose_model")
include(":shared:core-detection")
include(":shared:core-prayer")
include(":shared:core-data")
include(":tools:replay")
include(":wearApp")
