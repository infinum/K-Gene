import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform.min)
    alias(libs.plugins.gradle.maven.publish)
}

kotlin {
    explicitApi()

    @OptIn(org.jetbrains.kotlin.gradle.dsl.abi.ExperimentalAbiValidation::class)
    abiValidation { enabled = true }

    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

    sourceSets.jvmTest.dependencies { implementation(kotlin("test")) }
}

tasks.withType<Test>().configureEach { useJUnitPlatform() }

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

mavenPublishing { coordinates(artifactId = "kgene-runtime") }
