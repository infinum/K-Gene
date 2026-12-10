pluginManagement {
    val kotlinVersion = providers.gradleProperty("kotlin.version").getOrElse("2.5.0")
    repositories {
        mavenLocal()
        gradlePluginPortal()
        mavenCentral()
    }
    plugins {
        id("org.jetbrains.kotlin.multiplatform") version kotlinVersion
        id("com.infinum.kgene") version "0.1.0"
    }
}

dependencyResolutionManagement {
    repositories {
        mavenLocal()
        mavenCentral()
    }
}

rootProject.name = "kgene-sample-multiplatform"
