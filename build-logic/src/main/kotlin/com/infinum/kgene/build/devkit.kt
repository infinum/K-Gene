package com.infinum.kgene.build

import org.gradle.api.artifacts.VersionCatalogsExtension
import org.gradle.kotlin.dsl.getByType
import org.jetbrains.kotlin.compiler.plugin.devkit.BetaAndRc
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitPropertiesDsl

fun DevKitPropertiesDsl<*>.config() {
    pluginId.set("kgene")
    generatedClassesPackage.set("com.infinum.kgene")
    cliVersions(minimumKotlinVersion(), betaAndRc = BetaAndRc.NONE)
    companionLibrary(kgeneCoordinates("kgene-runtime"))
}

fun DevKitPropertiesDsl<*>.kgeneCoordinates(artifactId: String): String =
    "${project.group}:$artifactId:${project.version}"

private fun DevKitPropertiesDsl<*>.minimumKotlinVersion(): String =
    project.extensions.getByType<VersionCatalogsExtension>().named("libs")
        .findVersion("kotlinMin").get().requiredVersion
