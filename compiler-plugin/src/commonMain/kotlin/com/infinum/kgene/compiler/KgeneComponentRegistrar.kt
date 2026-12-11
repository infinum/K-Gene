package com.infinum.kgene.compiler

import java.io.File
import org.jetbrains.kotlin.backend.common.extensions.IrGenerationExtension
import org.jetbrains.kotlin.compiler.plugin.CompilerPluginRegistrar
import org.jetbrains.kotlin.compiler.plugin.devkit.DevKitComponentRegistrar
import org.jetbrains.kotlin.config.CompilerConfiguration

class KgeneComponentRegistrar : DevKitComponentRegistrar {
    override fun CompilerPluginRegistrar.ExtensionStorage.registerExtensions(configuration: CompilerConfiguration) {
        val manifest = configuration.get(KgeneKeys.MANIFEST) ?: return
        val offset = configuration.get(KgeneKeys.ID_OFFSET)?.toInt() ?: 0
        val config = KgeneConfig(
            manifestPath = manifest,
            idOffset = offset,
            excludeCalls = Regex(configuration.get(KgeneKeys.EXCLUDE_CALLS) ?: DEFAULT_EXCLUDED_CALLS),
            excludeFunctions = configuration.get(KgeneKeys.EXCLUDE_FUNCTIONS)?.let(::Regex),
            excludeFiles = configuration.get(KgeneKeys.EXCLUDE_FILES)?.let(::Regex),
            excludeAnnotations = Regex(configuration.get(KgeneKeys.EXCLUDE_ANNOTATIONS) ?: DEFAULT_EXCLUDED_ANNOTATIONS),
            module = configuration.get(KgeneKeys.MODULE) ?: "",
            rules = configuration.get(KgeneKeys.RULES)?.let { CustomRules.read(File(it)) }.orEmpty(),
        )
        IrGenerationExtension.registerExtension(KgeneIrExtension(config))
    }
}
