package com.infinum.kgene.runner

import java.io.File
import java.nio.file.Paths

internal data class MutantInfo(
    val id: Int,
    val file: String,
    val line: Int,
    val function: String,
    val operator: String,
    val description: String,
    val functionHash: String,
    val snippet: String,
    val note: String,
)

internal class RuleInfo(val name: String, val description: String, val action: String, val sites: Int)

internal class Manifest(val mutants: List<MutantInfo>, val pluginMillis: Long, val rules: List<RuleInfo>) {
    companion object {
        fun read(file: File, projectDir: File, operators: Regex?): Manifest {
            var pluginMillis = 0L
            val rules = mutableListOf<RuleInfo>()
            val root = projectDir.toPath().toAbsolutePath()
            val mutants = file.takeIf(File::exists)?.readLines().orEmpty().mapNotNull { line ->
                if (line.startsWith("#pluginMillis=")) {
                    pluginMillis = line.substringAfter('=').toLong()
                    return@mapNotNull null
                }
                if (line.startsWith("#rule=")) {
                    val r = line.removePrefix("#rule=").split('\t')
                    rules += RuleInfo(r[0], r.getOrElse(1) { "" }, r.getOrElse(2) { "" }, r.getOrElse(3) { "0" }.toInt())
                    return@mapNotNull null
                }
                if (line.isBlank() || line.startsWith("#")) return@mapNotNull null
                val f = line.split('\t')
                if (operators != null && !operators.matches(f[4])) return@mapNotNull null
                val path = runCatching { root.relativize(Paths.get(f[1]).toAbsolutePath()).toString() }.getOrDefault(f[1])
                MutantInfo(f[0].toInt(), path, f[2].toInt(), f[3], f[4], f[5], f[6], f.getOrElse(7) { "" }, f.getOrElse(8) { "" })
            }
            return Manifest(mutants, pluginMillis, rules)
        }
    }
}
