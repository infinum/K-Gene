import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.multiplatform.min)
    alias(libs.plugins.gradle.maven.publish)
}

kotlin {
    explicitApi()

    jvm { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }
}

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

mavenPublishing { coordinates(artifactId = "kgene-runtime") }
