plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    id("devkit.gradle")
    alias(libs.plugins.gradle.maven.publish)
    alias(libs.plugins.dokka)
    alias(libs.plugins.detekt)
    alias(libs.plugins.tapmoc)
}

kotlin {
    explicitApi()

    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation()
}

tapmoc { gradle("9.2.0") }

gradlePlugin {
    plugins {
        create("Kgene") {
            id = group.toString()
            displayName = "K-Gene"
            description = "Mutation testing for Kotlin through a compiler plugin"
            implementationClass = "com.infinum.kgene.gradle.KgeneSupportPlugin"
        }
    }
}

buildConfig {
    buildConfigField("MINIMUM_KOTLIN_VERSION", libs.versions.kotlinMin.get())
    buildConfigField("RUNNER_COORDINATES", "$group:kgene-runner:$version")
}

dependencies {
    compileOnly(libs.android.gradle.api) { isTransitive = false }
    testImplementation(kotlin("test"))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.test { useJUnitPlatform() }

apply(from = "../gradle/maven-publish.gradle")
apply(from = "../gradle/dokka.gradle")
apply(from = "../gradle/detekt.gradle")
