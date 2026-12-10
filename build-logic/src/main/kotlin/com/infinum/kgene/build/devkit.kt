package com.infinum.kgene.build

import org.jetbrains.kotlin.compiler.plugin.devkit.BetaAndRc
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitPropertiesDsl

fun DevKitPropertiesDsl<*>.config() {
    cliVersions("2.2.0", betaAndRc = BetaAndRc.NONE)
    companionLibrary(kgeneCoordinates("kgene-runtime"))
}

fun DevKitPropertiesDsl<*>.kgeneCoordinates(artifactId: String): String =
    "${project.group}:$artifactId:${project.version}"
