pluginManagement {
    includeBuild("../build-logic-settings")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins { id("devkit-included") }

rootProject.name = "runtime"
