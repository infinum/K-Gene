package com.infinum.kgene.compiler

import java.io.File
import java.nio.file.Files
import java.util.Base64
import org.jetbrains.kotlin.compiler.plugin.devkit.services.configurePlugin
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.test.builders.TestConfigurationBuilder
import org.jetbrains.kotlin.test.directives.CodegenTestDirectives
import org.jetbrains.kotlin.test.directives.FirDiagnosticsDirectives
import org.jetbrains.kotlin.test.directives.model.DirectivesContainer
import org.jetbrains.kotlin.test.directives.model.RegisteredDirectives
import org.jetbrains.kotlin.test.directives.model.SimpleDirectivesContainer
import org.jetbrains.kotlin.test.model.TestFile
import org.jetbrains.kotlin.test.model.TestModule
import org.jetbrains.kotlin.test.services.AdditionalSourceProvider
import org.jetbrains.kotlin.test.services.EnvironmentConfigurator
import org.jetbrains.kotlin.test.services.ServiceRegistrationData
import org.jetbrains.kotlin.test.services.TestModuleStructure
import org.jetbrains.kotlin.test.services.TestService
import org.jetbrains.kotlin.test.services.TestServices
import org.jetbrains.kotlin.test.services.moduleStructure
import org.jetbrains.kotlin.test.services.service

fun TestConfigurationBuilder.configureTests() {
    defaultDirectives {
        -CodegenTestDirectives.DUMP_IR
        -FirDiagnosticsDirectives.FIR_DUMP
    }
    useConfigurators(::KgeneOptionsConfigurator)
    useAdditionalSourceProviders(::LastManifestSourceProvider)
    configurePlugin(KgeneComponentRegistrar())
}

object KgeneTestDirectives : SimpleDirectivesContainer() {
    val KGENE_EXCLUDE_FUNCTIONS by stringDirective("Value of the excludeFunctions option")
    val KGENE_EXCLUDE_FILES by stringDirective("Value of the excludeFiles option")
    val KGENE_EXCLUDE_ANNOTATIONS by stringDirective("Value of the excludeAnnotations option")
    val KGENE_RULES by stringDirective("Custom mutant rules as the Gradle plugin encodes them (a Properties file), relative to the test data file")
}

class KgeneManifest(@Suppress("unused") testServices: TestServices) : TestService {
    val file: File by lazy { Files.createTempFile("kgene-manifest", ".tsv").toFile().apply { deleteOnExit() } }
}

val TestServices.kgeneManifest: KgeneManifest by TestServices.testServiceAccessor()

private class KgeneOptionsConfigurator(testServices: TestServices) : EnvironmentConfigurator(testServices) {
    override val directiveContainers: List<DirectivesContainer>
        get() = listOf(KgeneTestDirectives)

    override val additionalServices: List<ServiceRegistrationData>
        get() = listOf(service(::KgeneManifest))

    override fun configureCompilerConfiguration(configuration: CompilerConfiguration, module: TestModule) {
        val options = buildMap {
            put("manifest", testServices.kgeneManifest.file.path)
            module.directives[KgeneTestDirectives.KGENE_EXCLUDE_FUNCTIONS].singleOrNull()?.let { put("excludeFunctions", it) }
            module.directives[KgeneTestDirectives.KGENE_EXCLUDE_FILES].singleOrNull()?.let { put("excludeFiles", it) }
            module.directives[KgeneTestDirectives.KGENE_EXCLUDE_ANNOTATIONS].singleOrNull()?.let { put("excludeAnnotations", it) }
            module.directives[KgeneTestDirectives.KGENE_RULES].singleOrNull()?.let { name ->
                val rules = testServices.moduleStructure.originalTestDataFiles.first().resolveSibling(name).readBytes()
                put("rulesData", Base64.getEncoder().encodeToString(rules))
            }
        }
        val processor = KgeneCommandLineProcessor()
        options.forEach { (name, value) ->
            processor.processOption(processor.pluginOptions.single { it.optionName == name }, value, configuration)
        }
    }
}

private class LastManifestSourceProvider(testServices: TestServices) : AdditionalSourceProvider(testServices) {
    override fun produceAdditionalFiles(
        globalDirectives: RegisteredDirectives,
        module: TestModule,
        testModuleStructure: TestModuleStructure,
    ): List<TestFile> {
        val path = testServices.kgeneManifest.file.path.replace("$", "\${'$'}")
        val helper = Files.createTempFile("lastManifest", ".kt").toFile().apply {
            deleteOnExit()
            writeText(
                """
                |package com.infinum.kgene.compiler
                |
                |fun lastManifest(): List<String> = java.io.File(${"\"\"\""}$path${"\"\"\""}).readLines()
                |
                |fun lastMutants(): List<List<String>> = lastManifest().filterNot { it.startsWith("#") }.map { it.split("\t") }
                |""".trimMargin(),
            )
        }
        return listOf(helper.toTestFile("lastManifest.kt"))
    }
}
