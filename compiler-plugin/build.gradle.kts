plugins {
    id("devkit.compiler")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.gradle.maven.publish)
    alias(libs.plugins.dokka)
    alias(libs.plugins.detekt)
}

pluginDevKit {
    componentRegistrar = "com.infinum.kgene.compiler.KgeneComponentRegistrar"
    commandLineProcessor = "com.infinum.kgene.compiler.KgeneCommandLineProcessor"
    generateTestsClass = "com.infinum.kgene.compiler.GenerateTestsKt"
}

apply(from = "../gradle/maven-publish.gradle")
apply(from = "../gradle/dokka.gradle")
apply(from = "../gradle/detekt.gradle")

configurations.named("defaultTestDataLibrariesJs") {
    exclude(group = group.toString(), module = "kgene-runtime")
}


dependencies { "commonMainImplementation"(libs.serialization.json) }
