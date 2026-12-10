plugins {
    id("devkit.compiler")
    alias(libs.plugins.gradle.maven.publish)
}

pluginDevKit {
    componentRegistrar = "com.infinum.kgene.KgeneComponentRegistrar"
    commandLineProcessor = "com.infinum.kgene.KgeneCommandLineProcessor"
    generateTestsEnabled = false
}

mavenPublishing { coordinates(artifactId = "kgene-compiler-plugin") }

configurations.named("defaultTestDataLibrariesJs") {
    exclude(group = group.toString(), module = "kgene-runtime")
}
