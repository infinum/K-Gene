package com.infinum.kgene.gradle

import java.io.File
import org.gradle.api.GradleException
import org.gradle.api.Project
import org.gradle.api.file.Directory
import org.gradle.api.file.RegularFile
import org.gradle.api.provider.Property
import org.gradle.api.provider.Provider
import org.jetbrains.kotlin.gradle.plugin.KotlinTarget
import org.jetbrains.kotlin.gradle.plugin.SubpluginOption

internal class KgeneSettings(private val project: Project, extension: KgeneExtension, private val idOffset: Int) {
    val multipleTargets: Property<Boolean> = project.objects.property(Boolean::class.java).convention(false)
    private val properties = project.providers
    private val projectDirectory = project.layout.projectDirectory
    private val modulePath = project.path

    fun manifest(target: KotlinTarget): Provider<RegularFile> = outputDir(target).map { it.file("mutants.tsv") }

    fun reportDir(target: KotlinTarget): Provider<Directory> = outputDir(target).map { it.dir("report") }

    private fun outputDir(target: KotlinTarget): Provider<Directory> {
        val targetName = target.name
        return project.layout.buildDirectory.dir(multipleTargets.map { multiple -> if (multiple) "kgene/$targetName" else "kgene" })
    }

    val classes: Provider<String> = property("classes")
    val operators: Provider<String> = property("operators").orElse(extension.operators)
    val timeoutFloor: Provider<Long> = property("timeoutFloor").map(::millis).orElse(extension.timeoutFloor)
    val fullMatrix: Provider<Boolean> = property("fullMatrix").map(::flag).orElse(extension.fullMatrix)
    val androidVariant: Provider<String> = property("androidVariant").orElse(extension.androidVariant)
    private val mutateGenerated: Provider<Boolean> = property("mutateGenerated").map(::flag).orElse(extension.mutateGenerated)
    val customSources: Provider<Directory> = property("customSources").map(projectDirectory::dir).orElse(extension.customSources)
    private val rulesFile: Provider<RegularFile> = property("rules").map(projectDirectory::file).orElse(extension.rules)
    val rules: Provider<File> = rulesFile.map(RegularFile::getAsFile)
    private val excludeCalls: Provider<List<String>> = property("excludeCalls").map(::listOf).orElse(extension.excludeCalls)
    private val excludeFunctions: Provider<List<String>> = property("excludeFunctions").map(::listOf).orElse(extension.excludeFunctions)
    private val excludeAnnotations: Provider<List<String>> = property("excludeAnnotations").map(::listOf).orElse(extension.excludeAnnotations)

    fun compilerOptions(target: KotlinTarget): Provider<List<SubpluginOption>> {
        val excludedFiles = mutateGenerated.zip(project.layout.buildDirectory) { mutate, buildDirectory ->
            listOfNotNull(SubpluginOption("excludeFiles", underDirectory(buildDirectory.asFile)).takeUnless { mutate })
        }
        val excluded = excludeCalls.zip(excludeFunctions) { calls, functions ->
            listOfNotNull(regexOption("excludeCalls", calls), regexOption("excludeFunctions", functions))
        }.zip(excludeAnnotations) { options, annotations -> options + listOfNotNull(regexOption("excludeAnnotations", annotations)) }
            .zip(excludedFiles, List<SubpluginOption>::plus)
        val rulesOption = properties.fileContents(rulesFile).asText.zip(rules) { json, file ->
            listOf(SubpluginOption("rulesData", CustomRulesFile.encode(json, file.path)))
        }.orElse(emptyList())
        return manifest(target).zip(rulesOption) { manifestFile, rulesOptions ->
            listOf(
                SubpluginOption("manifest", manifestFile.asFile.absolutePath),
                SubpluginOption("module", modulePath),
                SubpluginOption("idOffset", idOffset.toString()),
            ) + rulesOptions
        }.zip(excluded, List<SubpluginOption>::plus)
    }

    private fun property(name: String): Provider<String> = properties.gradleProperty("kgene.$name")

    private fun regexOption(name: String, patterns: List<String>): SubpluginOption? =
        patterns.takeIf { it.isNotEmpty() }?.let { SubpluginOption(name, it.joinToString("|") { pattern -> "(?:$pattern)" }) }
}

private fun flag(value: String): Boolean = value.isEmpty() || value.toBoolean()

private fun underDirectory(directory: File): String {
    val caseInsensitive = if (File.separatorChar == '\\') "(?i)" else ""
    return caseInsensitive + Regex.escape(directory.absolutePath.replace('\\', '/') + "/") + ".*"
}

private fun millis(value: String): Long =
    value.toLongOrNull() ?: throw GradleException("-Pkgene.timeoutFloor must be a whole number of milliseconds, but was '$value'.")
