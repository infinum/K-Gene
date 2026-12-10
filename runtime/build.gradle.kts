import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform.min)
    alias(libs.plugins.gradle.maven.publish)
    alias(libs.plugins.dokka)
    alias(libs.plugins.detekt)
}

kotlin {
    explicitApi()

    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation { enabled = true }

    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

    sourceSets.jvmTest.dependencies { implementation(kotlin("test")) }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

tasks.named("check") { dependsOn("checkLegacyAbi") }

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

apply(from = "../gradle/maven-publish.gradle")
apply(from = "../gradle/dokka.gradle")
apply(from = "../gradle/detekt.gradle")
