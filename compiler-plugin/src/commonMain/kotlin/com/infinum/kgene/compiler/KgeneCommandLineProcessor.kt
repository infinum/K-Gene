package com.infinum.kgene.compiler

import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitCLP
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

internal const val DEFAULT_EXCLUDED_ANNOTATIONS = "androidx\\.compose\\.runtime\\.Composable"

internal const val DEFAULT_EXCLUDED_CALLS = "(?i)(.*\\.logging\\..*|.*kermit.*|.*timber.*|.*\\.(print|println|log|logd|logi|logw|loge)|kotlin\\.io\\..*)"

internal object KgeneKeys {
    val MANIFEST = CompilerConfigurationKey<String>("kgene manifest path")
    val ID_OFFSET = CompilerConfigurationKey<String>("kgene mutant id offset")
    val EXCLUDE_CALLS = CompilerConfigurationKey<String>("kgene calls never removed")
    val EXCLUDE_FUNCTIONS = CompilerConfigurationKey<String>("kgene functions never mutated")
    val EXCLUDE_FILES = CompilerConfigurationKey<String>("kgene source files never mutated")
    val EXCLUDE_ANNOTATIONS = CompilerConfigurationKey<String>("kgene annotations whose functions are never mutated")
    val MODULE = CompilerConfigurationKey<String>("kgene module path")
    val RULES = CompilerConfigurationKey<String>("kgene custom mutant rules, Base64 of a Properties text")
}

class KgeneCommandLineProcessor : DevKitCLP {
    override val pluginOptions: Collection<CliOption> = listOf(
        CliOption("manifest", "<path>", "Where to write the mutant manifest", required = true),
        CliOption("idOffset", "<int>", "First mutant id, to keep ids unique across modules", required = false),
        CliOption("excludeCalls", "<regex>", "Fully qualified callees whose calls are never removed", required = false),
        CliOption("excludeFunctions", "<regex>", "Fully qualified functions that are never mutated", required = false),
        CliOption("excludeFiles", "<regex>", "Source file paths, with / separators, that are never mutated", required = false),
        CliOption("excludeAnnotations", "<regex>", "Fully qualified annotations whose functions and lambdas are never mutated", required = false),
        CliOption("module", "<path>", "Gradle path of the module, for custom mutant targets", required = false),
        CliOption("rulesData", "<base64>", "Custom mutants, as the Gradle plugin encodes them from the rules JSON file", required = false),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            "manifest" -> configuration.put(KgeneKeys.MANIFEST, value)
            "idOffset" -> configuration.put(KgeneKeys.ID_OFFSET, value)
            "excludeCalls" -> configuration.put(KgeneKeys.EXCLUDE_CALLS, value)
            "excludeFunctions" -> configuration.put(KgeneKeys.EXCLUDE_FUNCTIONS, value)
            "excludeFiles" -> configuration.put(KgeneKeys.EXCLUDE_FILES, value)
            "excludeAnnotations" -> configuration.put(KgeneKeys.EXCLUDE_ANNOTATIONS, value)
            "module" -> configuration.put(KgeneKeys.MODULE, value)
            "rulesData" -> configuration.put(KgeneKeys.RULES, value)
        }
    }
}
