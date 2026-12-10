package io.kgene.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

const val DEFAULT_EXCLUDED_CALLS = "(?i)(.*\\.logging\\..*|.*kermit.*|.*timber.*|.*\\.(print|println|log|logd|logi|logw|loge)|kotlin\\.io\\..*)"

object KgeneKeys {
    val MANIFEST = CompilerConfigurationKey<String>("kgene manifest path")
    val ID_OFFSET = CompilerConfigurationKey<String>("kgene mutant id offset")
    val EXCLUDE_CALLS = CompilerConfigurationKey<String>("kgene calls never removed")
    val EXCLUDE_FUNCTIONS = CompilerConfigurationKey<String>("kgene functions never mutated")
    val MODULE = CompilerConfigurationKey<String>("kgene module path")
    val RULES = CompilerConfigurationKey<String>("kgene custom mutant rules file")
}

@OptIn(ExperimentalCompilerApi::class)
class KgeneCommandLineProcessor : CommandLineProcessor {
    override val pluginId = "kgene"
    override val pluginOptions = listOf(
        CliOption("manifest", "<path>", "Where to write the mutant manifest", required = true),
        CliOption("idOffset", "<int>", "First mutant id, to keep ids unique across modules", required = false),
        CliOption("excludeCalls", "<regex>", "Fully qualified callees whose calls are never removed", required = false),
        CliOption("excludeFunctions", "<regex>", "Fully qualified functions that are never mutated", required = false),
        CliOption("module", "<path>", "Gradle path of the module, for custom mutant targets", required = false),
        CliOption("rules", "<path>", "JSON file with custom mutants", required = false),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            "manifest" -> configuration.put(KgeneKeys.MANIFEST, value)
            "idOffset" -> configuration.put(KgeneKeys.ID_OFFSET, value)
            "excludeCalls" -> configuration.put(KgeneKeys.EXCLUDE_CALLS, value)
            "excludeFunctions" -> configuration.put(KgeneKeys.EXCLUDE_FUNCTIONS, value)
            "module" -> configuration.put(KgeneKeys.MODULE, value)
            "rules" -> configuration.put(KgeneKeys.RULES, value)
        }
    }
}

@OptIn(ExperimentalCompilerApi::class)
class KgeneRegistrar : CompilerPluginRegistrar() {
    override val supportsK2 = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val manifest = configuration.get(KgeneKeys.MANIFEST) ?: return
        val offset = configuration.get(KgeneKeys.ID_OFFSET)?.toInt() ?: 0
        val config = KgeneConfig(
            manifestPath = manifest,
            idOffset = offset,
            excludeCalls = Regex(configuration.get(KgeneKeys.EXCLUDE_CALLS) ?: DEFAULT_EXCLUDED_CALLS),
            excludeFunctions = configuration.get(KgeneKeys.EXCLUDE_FUNCTIONS)?.let(::Regex),
            module = configuration.get(KgeneKeys.MODULE) ?: "",
            rules = configuration.get(KgeneKeys.RULES)?.let(CustomRules::read).orEmpty(),
        )
        IrGenerationExtension.registerExtension(KgeneIrExtension(config))
    }
}
