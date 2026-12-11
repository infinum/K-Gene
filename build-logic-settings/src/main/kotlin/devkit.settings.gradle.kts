import java.util.Properties

plugins {
    kotlin("compiler.plugin.devkit")
}

run {
    val repositoryRoot =
        generateSequence(settings.rootDir) { it.parentFile }
            .first { it.resolve("build-logic-settings").isDirectory }
    val repositoryProperties =
        Properties().apply { repositoryRoot.resolve("gradle.properties").reader().use(::load) }
    val group = repositoryProperties.getProperty("GROUP")
    val version = repositoryProperties.getProperty("VERSION_NAME")

    gradle.lifecycle.beforeProject {
        this.group = group
        this.version = version
    }
}

dependencyResolutionManagement {
    repositories {
        mavenCentral()
        google { content { includeGroup("com.android.tools.build") } }
    }
}
