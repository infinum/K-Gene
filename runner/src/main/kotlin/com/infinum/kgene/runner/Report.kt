package com.infinum.kgene.runner

import java.io.File

internal class Report(
    private val options: Options,
    private val manifest: Manifest,
    private val baseline: Baseline,
    private val results: List<MutantResult>,
    private val timings: Timings,
) {
    private val counts = Status.entries.associateWith { status -> results.count { it.status == status } }
    private val detected = counts.getValue(Status.KILLED) + counts.getValue(Status.TIMED_OUT)
    private val covered = results.size - counts.getValue(Status.NO_COVERAGE)

    fun summaryLine() =
        "kgene: score ${percent(detected, results.size)} (covered-only ${percent(detected, covered)}), " +
            "${results.size} mutants, ${counts.getValue(Status.SURVIVED)} survived, " +
            "${counts.getValue(Status.NO_COVERAGE)} no coverage; report ${File(options.reportDir, "kgene-report.html")}"

    fun write() {
        options.reportDir.mkdirs()
        File(options.reportDir, "kgene-report.md").writeText(markdown())
        val data = json()
        File(options.reportDir, "kgene-report.json").writeText(data)
        val template = Report::class.java.getResource("/kgene/report.html")!!.readText()
        File(options.reportDir, "kgene-report.html").writeText(template.replace("/*KGENE_DATA*/null", data.replace("</", "<\\/")))
    }

    private fun markdown() = buildString {
        appendLine("# K-Gene mutation report")
        appendLine()
        appendLine("| | |")
        appendLine("|---|---|")
        appendLine("| Mutation score | **${percent(detected, results.size)}** ($detected / ${results.size}) |")
        appendLine("| Score on covered code | ${percent(detected, covered)} ($detected / $covered) |")
        Status.entries.forEach { appendLine("| ${it.name.lowercase().replace('_', ' ')} | ${counts.getValue(it)} |") }
        appendLine("| Tests | ${baseline.tests.size} (${baseline.failing.size} failing in baseline, excluded) |")
        appendLine("| Mode | ${if (options.fullMatrix) "full matrix (every covering test per mutant)" else "stop at first kill"} |")
        appendLine()

        appendLine("## Where the time went")
        appendLine()
        val testRuns = results.sumOf { it.testsRun }
        val testMillis = results.sumOf { it.testMillis }
        val mutantWall = results.sumOf { it.wallMillis }
        appendLine("| Phase | ms |")
        appendLine("|---|---:|")
        appendLine("| compiler plugin (IR transform, inside compileKotlinJvm) | ${manifest.pluginMillis} |")
        timings.phases.forEach { (name, millis) -> appendLine("| $name | $millis |") }
        appendLine("| total in runner | ${timings.phases.values.sum()} |")
        appendLine()
        appendLine("| Mutant phase breakdown | |")
        appendLine("|---|---:|")
        appendLine("| test executions | $testRuns |")
        appendLine("| time inside test bodies (ms) | $testMillis |")
        appendLine("| launcher + discovery overhead (ms) | ${mutantWall - testMillis} |")
        appendLine("| avg ms per execution | ${if (testRuns == 0) 0 else mutantWall / testRuns} |")
        appendLine("| avg covering tests per covered mutant | ${if (covered == 0) 0 else results.sumOf { it.coveringTests } / covered} |")
        appendLine("| baseline test time (sum of tests, ms) | ${baseline.tests.sumOf { it.millis }} |")
        appendLine()

        appendLine("## By operator")
        appendLine()
        appendLine("| Operator | Mutants | Killed | Survived | No coverage |")
        appendLine("|---|---:|---:|---:|---:|")
        results.groupBy { it.mutant.operator }.toSortedMap().forEach { (operator, group) ->
            appendLine(
                "| $operator | ${group.size} | ${group.count { it.status == Status.KILLED || it.status == Status.TIMED_OUT }} | " +
                    "${group.count { it.status == Status.SURVIVED }} | ${group.count { it.status == Status.NO_COVERAGE }} |",
            )
        }
        appendLine()

        appendLine("## Survived (tests ran the code but none failed)")
        appendLine()
        mutantTable(results.filter { it.status == Status.SURVIVED })

        appendLine("## Slowest mutants")
        appendLine()
        appendLine("| ms | tests run | status | where | change |")
        appendLine("|---:|---:|---|---|---|")
        results.sortedByDescending { it.wallMillis }.take(15).forEach {
            appendLine("| ${it.wallMillis} | ${it.testsRun} | ${it.status} | ${it.mutant.file}:${it.mutant.line} | ${it.mutant.description} |")
        }
        appendLine()

        appendLine("## Tests that killed nothing")
        appendLine()
        val killers = results.flatMap { it.killedBy }.toSet()
        val idle = baseline.tests.filter { it.passed && it.name !in killers }
        appendLine(
            if (options.fullMatrix) {
                "Every covering test ran against every mutant, so these tests detected no mutant."
            } else {
                "Runs stopped at the first kill, so a test listed here may still kill mutants another test killed first. Use --full-matrix to be sure."
            },
        )
        appendLine()
        appendLine("${idle.size} of ${baseline.tests.count { it.passed }} passing tests. ${idle.count { it.coverage.isEmpty() }} of them reach no mutated code at all.")
        appendLine()
        idle.sortedBy { it.name }.take(200).forEach { appendLine("- ${it.name} (reaches ${it.coverage.size} mutants)") }
        appendLine()

        appendLine("## No coverage, by file")
        appendLine()
        results.filter { it.status == Status.NO_COVERAGE }.groupBy { it.mutant.file }.entries
            .sortedByDescending { it.value.size }.forEach { (file, group) -> appendLine("- $file: ${group.size}") }
    }

    private fun StringBuilder.mutantTable(rows: List<MutantResult>) {
        appendLine("| Where | Function | Change | Code | Covering tests |")
        appendLine("|---|---|---|---|---:|")
        rows.sortedWith(compareBy({ it.mutant.file }, { it.mutant.line })).forEach {
            appendLine(
                "| ${it.mutant.file}:${it.mutant.line} | ${it.mutant.function.substringAfterLast('.')} | ${it.mutant.description} | " +
                    "`${it.mutant.snippet.replace("|", "\\|").replace("`", "'")}` | ${it.coveringTests} |",
            )
        }
        appendLine()
    }

    private fun json() = buildString {
        val timedOutMillis = results.filter { it.status == Status.TIMED_OUT }.sumOf { it.wallMillis }
        val mutantWall = results.sumOf { it.wallMillis }
        val bodyMillis = results.filter { it.status != Status.TIMED_OUT }.sumOf { it.testMillis }
        append("{\"module\":${q(options.module)},\"fullMatrix\":${options.fullMatrix},")
        append("\"score\":${if (results.isEmpty()) 0.0 else detected.toDouble() / results.size},")
        append("\"counts\":{${Status.entries.joinToString(",") { "\"${it.name}\":${counts.getValue(it)}" }}},")
        append("\"timingsMillis\":{\"compilerPlugin\":${manifest.pluginMillis},")
        append(timings.phases.entries.joinToString(",") { "${q(it.key)}:${it.value}" })
        append("},\"mutantPhase\":{\"testBodies\":$bodyMillis,\"timeouts\":$timedOutMillis,")
        append("\"overhead\":${maxOf(0, mutantWall - bodyMillis - timedOutMillis)},\"executions\":${results.sumOf { it.testsRun }}},")
        append("\"rules\":[")
        append(manifest.rules.joinToString(",") { "{\"name\":${q(it.name)},\"description\":${q(it.description)},\"action\":${q(it.action)},\"sites\":${it.sites}}" })
        append("],\"tests\":[")
        val killers = results.flatMap { it.killedBy }.groupingBy { it }.eachCount()
        append(
            baseline.tests.joinToString(",") { t ->
                "{\"name\":${q(t.name)},\"millis\":${t.millis},\"passed\":${t.passed},\"reaches\":${t.coverage.size},\"kills\":${killers[t.name] ?: 0}}"
            },
        )
        append("],\"baselineFailing\":[${baseline.failing.joinToString(",") { q(it.name) }}],\"sources\":{")
        append(
            results.map { it.mutant.file }.distinct().mapNotNull { path ->
                val file = File(path).let { if (it.isAbsolute) it else File(options.projectDir, path) }
                if (file.isFile) "${q(path)}:${q(file.readText())}" else null
            }.joinToString(","),
        )
        append("},\"mutants\":[")
        append(
            results.joinToString(",") { r ->
                "{\"id\":${r.mutant.id},\"file\":${q(r.mutant.file)},\"line\":${r.mutant.line},\"function\":${q(r.mutant.function)}," +
                    "\"operator\":${q(r.mutant.operator)},\"change\":${q(r.mutant.description)},\"code\":${q(r.mutant.snippet)}," +
                    "\"functionHash\":${q(r.mutant.functionHash)},\"note\":${q(r.mutant.note)},\"status\":\"${r.status}\",\"killedBy\":[${r.killedBy.joinToString(",", transform = ::q)}]," +
                    "\"killedByError\":${r.killedByError?.let(::q) ?: "null"}," +
                    "\"coveringTests\":${r.coveringTests},\"testsRun\":${r.testsRun},\"millis\":${r.wallMillis}}"
            },
        )
        append("]}")
    }

    private fun q(value: String) = buildString {
        append('"')
        value.forEach { c ->
            when {
                c == '"' -> append("\\\"")
                c == '\\' -> append("\\\\")
                c == '\n' -> append("\\n")
                c == '\r' -> append("\\r")
                c == '\t' -> append("\\t")
                c < ' ' -> append("\\u%04x".format(c.code))
                else -> append(c)
            }
        }
        append('"')
    }

    private fun percent(part: Int, whole: Int) = if (whole == 0) "n/a" else "%.1f%%".format(part * 100.0 / whole)
}
