package com.infinum.kgene.gradle

import java.io.File
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

internal class KgeneSettings(project: Project, extension: KgeneExtension) {
    private val properties = project.providers
    private val projectDirectory = project.layout.projectDirectory
    private val modulePath = project.path

    val manifest: Provider<RegularFile> = project.layout.buildDirectory.file("kgene/mutants.tsv")
    val reportDir: Provider<Directory> = project.layout.buildDirectory.dir("kgene/report")
    val classes: Provider<String> = property("classes")
    val operators: Provider<String> = property("operators").orElse(extension.operators)
    val timeoutFloor: Provider<Long> = property("timeoutFloor").map(String::toLong).orElse(extension.timeoutFloor)
    val fullMatrix: Provider<Boolean> = property("fullMatrix").map { it.isEmpty() || it.toBoolean() }.orElse(extension.fullMatrix)
    val customSources: Provider<Directory> = property("customSources").map(projectDirectory::dir).orElse(extension.customSources)
    private val rules: Provider<File> = property("rules").map(projectDirectory::file).orElse(extension.rules).map(RegularFile::getAsFile)
    private val excludeCalls: Provider<List<String>> = property("excludeCalls").map(::listOf).orElse(extension.excludeCalls)
    private val excludeFunctions: Provider<List<String>> = property("excludeFunctions").map(::listOf).orElse(extension.excludeFunctions)

    fun compilerOptions(): Provider<List<SubpluginOption>> {
        val excluded = excludeCalls.zip(excludeFunctions) { calls, functions ->
            listOfNotNull(regexOption("excludeCalls", calls), regexOption("excludeFunctions", functions))
        }
        val rulesOption = rules.map { file -> listOfNotNull(file.takeIf(File::isFile)?.let { SubpluginOption("rules", it.absolutePath) }) }
            .orElse(emptyList())
        return manifest.zip(rulesOption) { manifestFile, rulesOptions ->
            listOf(SubpluginOption("manifest", manifestFile.asFile.absolutePath), SubpluginOption("module", modulePath)) + rulesOptions
        }.zip(excluded, List<SubpluginOption>::plus)
    }

    private fun property(name: String): Provider<String> = properties.gradleProperty("kgene.$name")

    private fun regexOption(name: String, patterns: List<String>): SubpluginOption? =
        patterns.takeIf { it.isNotEmpty() }?.let { SubpluginOption(name, it.joinToString("|") { pattern -> "(?:$pattern)" }) }
}
