pluginManagement {
    includeBuild("./build-logic-settings")
    includeBuild("./build-logic")
    repositories {
        gradlePluginPortal()
        mavenCentral()
    }
}

plugins { id("devkit") }

pluginDevKit {
    includeBuildWithChecks("gradle-plugin")
    includeBuildWithChecks("runtime")
}

rootProject.name = "kgene"

include("compiler-plugin")

include("gradle-plugin-test")

include("runner")

includeBuild(".")
