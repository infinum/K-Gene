package com.infinum.kgene.build

import org.gradle.api.Project

private val projectNamesByArtifactId =
    mapOf("kgene-runtime" to "runtime", "kgene-compiler-plugin" to "compiler-plugin")

fun Project.substituteKgeneArtifacts() {
    configurations.configureEach {
        resolutionStrategy.dependencySubstitution {
            projectNamesByArtifactId.forEach { (artifactId, projectName) ->
                substitute(module("$group:$artifactId")).using(module("$group:$projectName:$version"))
            }
        }
    }
}
