package io.kmut.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

const val DEFAULT_EXCLUDED_CALLS = "(?i)(.*\\.logging\\..*|.*kermit.*|.*timber.*|.*\\.(print|println|log|logd|logi|logw|loge)|kotlin\\.io\\..*)"

object KmutKeys {
    val MANIFEST = CompilerConfigurationKey<String>("kmut manifest path")
    val ID_OFFSET = CompilerConfigurationKey<String>("kmut mutant id offset")
    val EXCLUDE_CALLS = CompilerConfigurationKey<String>("kmut calls never removed")
    val EXCLUDE_FUNCTIONS = CompilerConfigurationKey<String>("kmut functions never mutated")
}

@OptIn(ExperimentalCompilerApi::class)
class KmutCommandLineProcessor : CommandLineProcessor {
    override val pluginId = "kmut"
    override val pluginOptions = listOf(
        CliOption("manifest", "<path>", "Where to write the mutant manifest", required = true),
        CliOption("idOffset", "<int>", "First mutant id, to keep ids unique across modules", required = false),
        CliOption("excludeCalls", "<regex>", "Fully qualified callees whose calls are never removed", required = false),
        CliOption("excludeFunctions", "<regex>", "Fully qualified functions that are never mutated", required = false),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            "manifest" -> configuration.put(KmutKeys.MANIFEST, value)
            "idOffset" -> configuration.put(KmutKeys.ID_OFFSET, value)
            "excludeCalls" -> configuration.put(KmutKeys.EXCLUDE_CALLS, value)
            "excludeFunctions" -> configuration.put(KmutKeys.EXCLUDE_FUNCTIONS, value)
        }
    }
}

@OptIn(ExperimentalCompilerApi::class)
class KmutRegistrar : CompilerPluginRegistrar() {
    override val supportsK2 = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val manifest = configuration.get(KmutKeys.MANIFEST) ?: return
        val offset = configuration.get(KmutKeys.ID_OFFSET)?.toInt() ?: 0
        val config = KmutConfig(
            manifestPath = manifest,
            idOffset = offset,
            excludeCalls = Regex(configuration.get(KmutKeys.EXCLUDE_CALLS) ?: DEFAULT_EXCLUDED_CALLS),
            excludeFunctions = configuration.get(KmutKeys.EXCLUDE_FUNCTIONS)?.let(::Regex),
        )
        IrGenerationExtension.registerExtension(KmutIrExtension(config))
    }
}
