plugins {
    alias(libs.plugins.kotlin.multiplatform) apply false
    alias(libs.plugins.kotlin.jvm) apply false
}

tasks.named("publishToMavenLocal") {
    dependsOn(
        gradle.includedBuild("runtime").task(":publishToMavenLocal"),
        gradle.includedBuild("gradle-plugin").task(":publishToMavenLocal"),
    )
}

listOf("detekt", "dokkaGenerate").forEach { taskName ->
    tasks.register(taskName) {
        dependsOn(
            gradle.includedBuild("runtime").task(":$taskName"),
            gradle.includedBuild("gradle-plugin").task(":$taskName"),
        )
    }
}
