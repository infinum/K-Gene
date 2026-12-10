package com.infinum.kgene.compiler

import java.io.File

internal data class MutantRecord(
    val id: Int,
    val file: String,
    val line: Int,
    val function: String,
    val operator: String,
    val description: String,
    val functionHash: String,
    val snippet: String,
    val note: String = "",
)

internal object ManifestWriter {
    private val separators = Regex("[\t\r\n]+")

    fun write(file: File, mutants: List<MutantRecord>, rules: List<CustomRule>, pluginMillis: Long) {
        file.apply { parentFile.mkdirs() }.bufferedWriter().use { out ->
            out.write("#pluginMillis=$pluginMillis\n")
            rules.forEach { rule ->
                out.write("#rule=" + row(rule.name, rule.description, rule.action.jsonName, rule.sites) + "\n")
            }
            mutants.forEach { m ->
                out.write(row(m.id, m.file, m.line, m.function, m.operator, m.description, m.functionHash, m.snippet, m.note))
                out.write("\n")
            }
        }
    }

    private fun row(vararg cells: Any): String = cells.joinToString("\t") { it.toString().replace(separators, " ") }
}
