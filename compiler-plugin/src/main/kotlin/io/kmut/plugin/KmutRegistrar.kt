package io.kmut.plugin

import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.AbstractCliOption
import org.jetbrains.kotlin.compiler.plugin.CliOption
import org.jetbrains.kotlin.compiler.plugin.CommandLineProcessor
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.ExperimentalCompilerApi
import org.jetbrains.kotlin.config.CompilerConfiguration
import org.jetbrains.kotlin.config.CompilerConfigurationKey

object KmutKeys {
    val MANIFEST = CompilerConfigurationKey<String>("kmut manifest path")
    val ID_OFFSET = CompilerConfigurationKey<String>("kmut mutant id offset")
}

@OptIn(ExperimentalCompilerApi::class)
class KmutCommandLineProcessor : CommandLineProcessor {
    override val pluginId = "kmut"
    override val pluginOptions = listOf(
        CliOption("manifest", "<path>", "Where to write the mutant manifest", required = true),
        CliOption("idOffset", "<int>", "First mutant id, to keep ids unique across modules", required = false),
    )

    override fun processOption(option: AbstractCliOption, value: String, configuration: CompilerConfiguration) {
        when (option.optionName) {
            "manifest" -> configuration.put(KmutKeys.MANIFEST, value)
            "idOffset" -> configuration.put(KmutKeys.ID_OFFSET, value)
        }
    }
}

@OptIn(ExperimentalCompilerApi::class)
class KmutRegistrar : CompilerPluginRegistrar() {
    override val supportsK2 = true

    override fun ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val manifest = configuration.get(KmutKeys.MANIFEST) ?: return
        val offset = configuration.get(KmutKeys.ID_OFFSET)?.toInt() ?: 0
        IrGenerationExtension.registerExtension(KmutIrExtension(manifest, offset))
    }
}
