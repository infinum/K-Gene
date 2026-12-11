package com.infinum.kgene.gradle

import groovy.json.JsonSlurper
import java.io.File
import java.util.Locale

internal const val REPORT_JSON = "kgene-report.json"
private const val REPORT_HTML = "kgene-report.html"
private const val REPORT_MD = "kgene-report.md"
private const val COMPILER_PLUGIN_TIMING = "compilerPlugin"

internal enum class ModuleStatus { COMPLETED, FAILED, SKIPPED }

internal data class ModuleCounts(
    val killed: Int,
    val survived: Int,
    val timedOut: Int,
    val noCoverage: Int,
    val killedByError: Int,
    val tests: Int,
    val runtimeMillis: Long,
) {
    val mutants: Int get() = killed + survived + timedOut + noCoverage
    val detected: Int get() = killed + timedOut
    val covered: Int get() = mutants - noCoverage

    operator fun plus(other: ModuleCounts) =
        ModuleCounts(
            killed + other.killed,
            survived + other.survived,
            timedOut + other.timedOut,
            noCoverage + other.noCoverage,
            killedByError + other.killedByError,
            tests + other.tests,
            runtimeMillis + other.runtimeMillis,
        )

    companion object {
        val ZERO = ModuleCounts(0, 0, 0, 0, 0, 0, 0)
    }
}

internal data class ModuleResult(
    val path: String,
    val target: String?,
    val reportDir: File?,
    val status: ModuleStatus,
    val counts: ModuleCounts?,
    val message: String? = null,
) {
    val label: String get() = target?.let { "$path ($it)" } ?: path
}

internal fun readModuleCounts(json: String): ModuleCounts {
    val report = JsonSlurper().parseText(json) as Map<*, *>
    val counts = report["counts"] as Map<*, *>
    val timings = report["timingsMillis"] as? Map<*, *> ?: emptyMap<Any, Any>()
    val mutants = report["mutants"] as? List<*> ?: emptyList<Any>()
    fun count(status: String) = (counts[status] as? Number)?.toInt() ?: 0
    return ModuleCounts(
        killed = count("KILLED"),
        survived = count("SURVIVED"),
        timedOut = count("TIMED_OUT"),
        noCoverage = count("NO_COVERAGE"),
        killedByError = mutants.count { (it as? Map<*, *>)?.get("killedByError") != null },
        tests = (report["tests"] as? List<*>)?.size ?: 0,
        runtimeMillis = timings.filterKeys { it != COMPILER_PLUGIN_TIMING }.values.sumOf { (it as? Number)?.toLong() ?: 0L },
    )
}

internal fun errorSummary(stderr: String, failure: String?): String? {
    val lines = stderr.lines().map(String::trimEnd).filter(String::isNotEmpty)
    return lines.lastOrNull { it.startsWith("kgene:") } ?: lines.firstOrNull { it.startsWith("Exception in thread") } ?: failure
}

internal class CombinedReport(modules: List<ModuleResult>, private val rootDir: File, private val outputDir: File) {
    val modules: List<ModuleResult> = modules.sortedWith(compareBy(ModuleResult::path, { it.target.orEmpty() }))
    private val completed = this.modules.filter { it.status == ModuleStatus.COMPLETED && it.counts != null }
    private val failed = this.modules.filter { it.status == ModuleStatus.FAILED }
    private val skipped = this.modules.filter { it.status == ModuleStatus.SKIPPED }
    val totals: ModuleCounts = completed.fold(ModuleCounts.ZERO) { sum, module -> sum + module.counts!! }

    fun summaryLine(): String =
        "kgene: combined score ${percent(totals.detected, totals.mutants)} (covered-only ${percent(totals.detected, totals.covered)}), " +
            "${totals.mutants} mutants in ${completed.size} modules, ${totals.survived} survived, ${totals.noCoverage} no coverage" +
            (if (failed.isEmpty()) "" else ", ${failed.size} failed") + "; report ${File(outputDir, REPORT_HTML)}"

    fun write() {
        outputDir.mkdirs()
        File(outputDir, REPORT_MD).writeText(markdown())
        File(outputDir, REPORT_JSON).writeText(json())
        File(outputDir, REPORT_HTML).writeText(html())
    }

    private fun htmlLink(module: ModuleResult) = module.reportDir?.let { File(it, REPORT_HTML).relativeTo(outputDir).invariantSeparatorsPath }

    private fun jsonPath(module: ModuleResult) = module.reportDir?.let { File(it, REPORT_JSON).relativeTo(rootDir).invariantSeparatorsPath }

    private fun totalRows(): List<Pair<String, String>> =
        listOf(
            "Mutation score" to "**${percent(totals.detected, totals.mutants)}** (${totals.detected} / ${totals.mutants})",
            "Score on covered code" to "${percent(totals.detected, totals.covered)} (${totals.detected} / ${totals.covered})",
            "Killed" to "${totals.killed}",
            "Survived" to "${totals.survived}",
            "Timed out" to "${totals.timedOut}",
            "No coverage" to "${totals.noCoverage}",
            "Killed by a JVM error" to "${totals.killedByError}",
            "Tests" to "${totals.tests}",
            "Runtime" to "${totals.runtimeMillis} ms",
        )

    private fun moduleCells(module: ModuleResult): List<String> {
        val counts = module.counts!!
        return listOf(
            percent(counts.detected, counts.mutants),
            percent(counts.detected, counts.covered),
            "${counts.mutants}",
            "${counts.survived}",
            "${counts.noCoverage}",
            "${counts.runtimeMillis}",
        )
    }

    fun markdown(): String = buildString {
        appendLine("# K-Gene combined mutation report")
        appendLine()
        appendLine("| | |")
        appendLine("|---|---|")
        totalRows().forEach { (name, value) -> appendLine("| $name | $value |") }
        appendLine()
        appendLine("## Modules")
        appendLine()
        appendLine("| Module | Score | Covered-only | Mutants | Survived | No coverage | Runtime (ms) |")
        appendLine("|---|---:|---:|---:|---:|---:|---:|")
        completed.forEach { module ->
            val name = htmlLink(module)?.let { "[${module.label}]($it)" } ?: module.label
            appendLine("| $name | ${moduleCells(module).joinToString(" | ")} |")
        }
        appendLine()
        notes("Failed", failed)
        notes("Skipped", skipped)
    }

    private fun StringBuilder.notes(title: String, modules: List<ModuleResult>) {
        if (modules.isEmpty()) return
        appendLine("## $title")
        appendLine()
        modules.forEach { appendLine("- ${it.label}: ${it.message ?: "no details"}") }
        appendLine()
    }

    fun json(): String = buildString {
        append("{\"score\":${ratio(totals.detected, totals.mutants)},\"coveredScore\":${ratio(totals.detected, totals.covered)},")
        append(countsJson(totals))
        append(",\"modules\":[")
        append(
            modules.joinToString(",") { module ->
                buildString {
                    append("{\"path\":${q(module.path)},\"target\":${module.target?.let(::q) ?: "null"},\"status\":\"${module.status}\",")
                    val counts = module.counts
                    if (module.status == ModuleStatus.COMPLETED && counts != null) {
                        append("\"reportPath\":${jsonPath(module)?.let(::q) ?: "null"},")
                        append("\"score\":${ratio(counts.detected, counts.mutants)},\"coveredScore\":${ratio(counts.detected, counts.covered)},")
                        append(countsJson(counts))
                    } else {
                        append("\"reportPath\":null,\"message\":${module.message?.let(::q) ?: "null"}")
                    }
                    append("}")
                }
            },
        )
        append("]}")
    }

    private fun countsJson(counts: ModuleCounts) =
        "\"counts\":{\"mutants\":${counts.mutants},\"KILLED\":${counts.killed},\"SURVIVED\":${counts.survived}," +
            "\"TIMED_OUT\":${counts.timedOut},\"NO_COVERAGE\":${counts.noCoverage},\"killedByError\":${counts.killedByError}}," +
            "\"tests\":${counts.tests},\"runtimeMillis\":${counts.runtimeMillis}"

    fun html(): String = buildString {
        appendLine("<!DOCTYPE html>")
        appendLine("<html lang=\"en\">")
        appendLine("<head>")
        appendLine("<meta charset=\"utf-8\">")
        appendLine("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        appendLine("<title>K-Gene combined mutation report</title>")
        appendLine("<style>$STYLE</style>")
        appendLine("</head>")
        appendLine("<body><div class=\"wrap\">")
        appendLine("<header><h1>K-Gene combined mutation report</h1><span class=\"sub\">${completed.size} modules</span></header>")
        appendLine("<div class=\"tiles\">")
        tile("Mutation score", percent(totals.detected, totals.mutants), "${totals.detected} / ${totals.mutants} detected", hero = true)
        tile("Covered-only", percent(totals.detected, totals.covered), "${totals.detected} / ${totals.covered} covered")
        tile("Killed", "${totals.killed}", "${totals.killedByError} by a JVM error")
        tile("Survived", "${totals.survived}", null)
        tile("Timed out", "${totals.timedOut}", null)
        tile("No coverage", "${totals.noCoverage}", null)
        tile("Tests", "${totals.tests}", "${totals.runtimeMillis} ms")
        appendLine("</div>")
        appendLine("<div class=\"card\"><h2>Modules</h2><table>")
        appendLine(
            "<thead><tr><th>Module</th><th class=\"num\">Score</th><th class=\"num\">Covered-only</th><th class=\"num\">Mutants</th>" +
                "<th class=\"num\">Survived</th><th class=\"num\">No coverage</th><th class=\"num\">Runtime (ms)</th></tr></thead><tbody>",
        )
        completed.forEach { module ->
            val name = htmlLink(module)?.let { "<a href=\"${escape(it)}\">${escape(module.label)}</a>" } ?: escape(module.label)
            appendLine("<tr><td>$name</td>${moduleCells(module).joinToString("") { "<td class=\"num\">${escape(it)}</td>" }}</tr>")
        }
        appendLine("</tbody></table></div>")
        htmlNotes("Failed", failed)
        htmlNotes("Skipped", skipped)
        appendLine("</div></body>")
        appendLine("</html>")
    }

    private fun StringBuilder.tile(name: String, value: String, note: String?, hero: Boolean = false) {
        append("<div class=\"card tile${if (hero) " hero" else ""}\"><div class=\"k\">${escape(name)}</div><div class=\"v\">${escape(value)}</div>")
        note?.let { append("<div class=\"note\">${escape(it)}</div>") }
        appendLine("</div>")
    }

    private fun StringBuilder.htmlNotes(title: String, modules: List<ModuleResult>) {
        if (modules.isEmpty()) return
        appendLine("<div class=\"card\"><h2>$title</h2><ul>")
        modules.forEach { appendLine("<li><b>${escape(it.label)}</b>: ${escape(it.message ?: "no details")}</li>") }
        appendLine("</ul></div>")
    }
}

private fun percent(part: Int, whole: Int) = if (whole == 0) "n/a" else String.format(Locale.ROOT, "%.1f%%", part * 100.0 / whole)

private fun ratio(part: Int, whole: Int) = if (whole == 0) 0.0 else part.toDouble() / whole

private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

private fun q(value: String) = buildString {
    append('"')
    value.forEach { c ->
        when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append(String.format(Locale.ROOT, "\\u%04x", c.code))
            else -> append(c)
        }
    }
    append('"')
}

private val STYLE =
    """
    :root { --page: #f9f9f9; --surface: #ffffff; --ink: #191919; --ink-2: #666666; --line: #e6e6e6; --hover: #f2f6fc; --link: #257de0; }
    @media (prefers-color-scheme: dark) {
      :root { --page: #0b0b0b; --surface: #191919; --ink: #efefef; --ink-2: #9c9c9c; --line: #2c2c2c; --hover: #1f2733; --link: #338ced; }
    }
    * { box-sizing: border-box; }
    body { margin: 0; background: var(--page); color: var(--ink); font: 14px/1.45 -apple-system, BlinkMacSystemFont, "Segoe UI", Inter, sans-serif; }
    a { color: var(--link); text-decoration: none; }
    a:hover { text-decoration: underline; }
    .wrap { max-width: 1440px; margin: 0 auto; padding: 24px; }
    header { display: flex; align-items: baseline; gap: 12px; flex-wrap: wrap; margin-bottom: 20px; }
    header h1 { font-size: 20px; margin: 0; font-weight: 650; }
    header .sub { color: var(--ink-2); }
    .card { background: var(--surface); border: 1px solid var(--line); border-radius: 10px; padding: 16px 18px; margin-bottom: 16px; }
    .card h2 { font-size: 13px; text-transform: uppercase; letter-spacing: .04em; color: var(--ink-2); margin: 0 0 12px; font-weight: 600; }
    .tiles { display: grid; grid-template-columns: 1.4fr repeat(6, 1fr); gap: 12px; margin-bottom: 16px; }
    .tiles .card { margin-bottom: 0; }
    .tile .v { font-size: 26px; font-weight: 650; font-variant-numeric: tabular-nums; }
    .tile.hero .v { font-size: 40px; line-height: 1.1; }
    .tile .k { color: var(--ink-2); font-size: 12.5px; }
    .tile .note { color: var(--ink-2); font-size: 12px; margin-top: 2px; }
    table { border-collapse: collapse; width: 100%; font-variant-numeric: tabular-nums; }
    th { text-align: left; font-size: 12px; color: var(--ink-2); font-weight: 600; padding: 6px 8px; border-bottom: 1px solid var(--line); white-space: nowrap; }
    th.num, td.num { text-align: right; }
    td { padding: 5px 8px; white-space: nowrap; border-bottom: 1px solid var(--line); }
    tbody tr:hover td { background: var(--hover); }
    ul { margin: 0; padding-left: 18px; }
    """.trimIndent()
