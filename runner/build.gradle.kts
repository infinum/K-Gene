import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.gradle.maven.publish)
}

kotlin { compilerOptions { jvmTarget = JvmTarget.JVM_17 } }

tasks.withType<JavaCompile>().configureEach { options.release = 17 }

sourceSets {
    main {
        kotlin.exclude("io/kgene/**")
        resources.exclude("kgene/**")
    }
}

mavenPublishing { coordinates(artifactId = "kgene-runner") }
