plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    id("devkit.gradle")
    alias(libs.plugins.gradle.maven.publish)
}

gradlePlugin {
    plugins {
        create("Kgene") {
            id = group.toString()
            displayName = "Kgene"
            description = "Kgene"
            implementationClass = "com.infinum.kgene.KgeneSupportPlugin"
        }
    }
}

mavenPublishing { coordinates(artifactId = "kgene-gradle-plugin") }
