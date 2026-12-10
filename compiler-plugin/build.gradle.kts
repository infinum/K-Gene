plugins {
    id("devkit.compiler")
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.gradle.maven.publish)
}

pluginDevKit {
    componentRegistrar = "com.infinum.kgene.compiler.KgeneComponentRegistrar"
    commandLineProcessor = "com.infinum.kgene.compiler.KgeneCommandLineProcessor"
    generateTestsClass = "com.infinum.kgene.compiler.GenerateTestsKt"
}

mavenPublishing { coordinates(artifactId = "kgene-compiler-plugin") }

configurations.named("defaultTestDataLibrariesJs") {
    exclude(group = group.toString(), module = "kgene-runtime")
}


dependencies { "commonMainImplementation"(libs.serialization.json) }
