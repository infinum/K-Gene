package io.kgene.runner

import io.kgene.runtime.KgeneState
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.discovery.ClassNameFilter
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.Launcher
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.TestPlan
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory
import java.io.File
import java.nio.file.Paths
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.system.exitProcess

class Options(
    val manifest: File,
    val reportDir: File,
    val projectDir: File,
    val module: String,
    val testRoots: List<File>,
    val classPattern: String,
    val fullMatrix: Boolean,
    val timeoutFactor: Long,
    val timeoutFloorMillis: Long,
    val operators: Regex?,
)

fun main(args: Array<String>) {
    val options = parseOptions(args)
    val timings = Timings()
    val mutants = timings.measure("read manifest") { Manifest.read(options.manifest, options.projectDir, options.operators) }
    val launcher = LauncherFactory.create()

    val plan = timings.measure("discover tests") {
        launcher.discover(
            LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClasspathRoots(options.testRoots.map { it.toPath() }.toSet()))
                .filters(ClassNameFilter.includeClassNamePatterns(options.classPattern))
                .build(),
        )
    }
    val baseline = timings.measure("baseline run with coverage") { BaselineRecorder(plan).run(launcher) }
    println("kgene: ${mutants.mutants.size} mutants, ${baseline.tests.size} tests (${baseline.failing.size} failing in baseline)")

    val executor = MutantExecutor(options)
    val results = timings.measure("mutant runs") {
        mutants.mutants.mapIndexed { index, mutant ->
            if (index % 100 == 0) println("kgene: mutant ${index + 1}/${mutants.mutants.size}")
            executor.run(mutant, baseline)
        }
    }
    executor.shutdown()

    val report = Report(options, mutants, baseline, results, timings)
    report.write()
    println(report.summaryLine())
    exitProcess(0)
}

private fun parseOptions(args: Array<String>): Options {
    val values = mutableMapOf<String, MutableList<String>>()
    var key: String? = null
    args.forEach { arg ->
        if (arg.startsWith("--")) {
            key = arg.removePrefix("--")
            values.getOrPut(key!!) { mutableListOf() }
        } else {
            values.getValue(key!!).add(arg)
        }
    }
    fun one(name: String) = values[name]?.singleOrNull() ?: error("missing --$name")
    return Options(
        manifest = File(one("manifest")),
        reportDir = File(one("report-dir")),
        projectDir = File(one("project-dir")),
        module = values["module"]?.singleOrNull() ?: "",
        testRoots = values["test-root"].orEmpty().map(::File).filter(File::exists),
        classPattern = values["classes"]?.singleOrNull() ?: ".*",
        fullMatrix = "full-matrix" in values,
        timeoutFactor = values["timeout-factor"]?.singleOrNull()?.toLong() ?: 10,
        timeoutFloorMillis = values["timeout-floor"]?.singleOrNull()?.toLong() ?: 2_000,
        operators = values["operators"]?.singleOrNull()?.let { Regex(it) },
    )
}

class Timings {
    val phases = linkedMapOf<String, Long>()

    fun <T> measure(name: String, block: () -> T): T {
        val started = System.nanoTime()
        try {
            return block()
        } finally {
            phases[name] = (System.nanoTime() - started) / 1_000_000
        }
    }
}

data class MutantInfo(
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

class RuleInfo(val name: String, val description: String, val action: String, val sites: Int)

class Manifest(val mutants: List<MutantInfo>, val pluginMillis: Long, val rules: List<RuleInfo>) {
    companion object {
        fun read(file: File, projectDir: File, operators: Regex?): Manifest {
            var pluginMillis = 0L
            val rules = mutableListOf<RuleInfo>()
            val root = projectDir.toPath().toAbsolutePath()
            val mutants = file.readLines().mapNotNull { line ->
                if (line.startsWith("#pluginMillis=")) {
                    pluginMillis = line.substringAfter('=').toLong()
                    return@mapNotNull null
                }
                if (line.startsWith("#rule=")) {
                    val r = line.removePrefix("#rule=").split('\t')
                    rules += RuleInfo(r[0], r.getOrElse(1) { "" }, r.getOrElse(2) { "" }, r.getOrElse(3) { "0" }.toInt())
                    return@mapNotNull null
                }
                if (line.isBlank()) return@mapNotNull null
                val f = line.split('\t')
                if (operators != null && !operators.matches(f[4])) return@mapNotNull null
                val path = runCatching { root.relativize(Paths.get(f[1]).toAbsolutePath()).toString() }.getOrDefault(f[1])
                MutantInfo(f[0].toInt(), path, f[2].toInt(), f[3], f[4], f[5], f[6], f.getOrElse(7) { "" }, f.getOrElse(8) { "" })
            }
            return Manifest(mutants, pluginMillis, rules)
        }
    }
}

class TestInfo(val uniqueId: String, val name: String, val millis: Long, val passed: Boolean, val coverage: Set<Int>)

class Baseline(val tests: List<TestInfo>) {
    val failing = tests.filterNot { it.passed }
    val coveringTests: Map<Int, List<TestInfo>> = buildMap<Int, MutableList<TestInfo>> {
        tests.filter { it.passed }.forEach { test -> test.coverage.forEach { id -> getOrPut(id) { mutableListOf() }.add(test) } }
    }.mapValues { (_, tests) -> tests.sortedBy { it.millis } }
}

private class BaselineRecorder(private val plan: TestPlan) : TestExecutionListener {
    private val started = mutableMapOf<String, Long>()
    private val hitsByTest = mutableMapOf<String, MutableSet<Int>>()
    private val containerHits = mutableMapOf<String, MutableSet<Int>>()
    private val results = mutableMapOf<String, Pair<Long, Boolean>>()
    private val identifiers = mutableMapOf<String, TestIdentifier>()

    fun run(launcher: Launcher): Baseline {
        KgeneState.drainHits()
        KgeneState.recording = true
        launcher.execute(plan, this)
        KgeneState.recording = false
        return Baseline(
            results.map { (id, result) ->
                TestInfo(id, describe(identifiers.getValue(id)), result.first, result.second, hitsByTest[id].orEmpty())
            },
        )
    }

    private fun describe(test: TestIdentifier): String {
        val parent = test.parentId.flatMap { plan.getTestIdentifier(it).let { p -> java.util.Optional.of(p.displayName) } }.orElse("")
        return "$parent.${test.displayName}"
    }

    override fun executionStarted(identifier: TestIdentifier) {
        val leftover = KgeneState.drainHits()
        identifier.parentId.ifPresent { parent -> containerHits.getOrPut(parent) { mutableSetOf() }.addAll(leftover.toList()) }
        if (identifier.isTest) started[identifier.uniqueId] = System.nanoTime()
    }

    override fun executionFinished(identifier: TestIdentifier, result: TestExecutionResult) {
        val hits = KgeneState.drainHits()
        if (identifier.isTest) {
            identifiers[identifier.uniqueId] = identifier
            hitsByTest.getOrPut(identifier.uniqueId) { mutableSetOf() }.addAll(hits.toList())
            val millis = (System.nanoTime() - (started[identifier.uniqueId] ?: System.nanoTime())) / 1_000_000
            results[identifier.uniqueId] = millis to (result.status == TestExecutionResult.Status.SUCCESSFUL)
        } else {
            val shared = (containerHits.remove(identifier.uniqueId) ?: mutableSetOf()).apply { addAll(hits.toList()) }
            if (shared.isNotEmpty()) {
                plan.getDescendants(identifier).filter { it.isTest }.forEach { test ->
                    hitsByTest.getOrPut(test.uniqueId) { mutableSetOf() }.addAll(shared)
                }
            }
        }
    }
}

enum class Status { KILLED, SURVIVED, NO_COVERAGE, TIMED_OUT }

class MutantResult(
    val mutant: MutantInfo,
    val status: Status,
    val killedBy: List<String>,
    val coveringTests: Int,
    val testsRun: Int,
    val wallMillis: Long,
    val testMillis: Long,
)

private class MutantExecutor(private val options: Options) {
    private var executor: ExecutorService = Executors.newSingleThreadExecutor(::daemon)
    private var launcher: Launcher = LauncherFactory.create()

    fun run(mutant: MutantInfo, baseline: Baseline): MutantResult {
        val covering = baseline.coveringTests[mutant.id].orEmpty()
        if (covering.isEmpty()) return MutantResult(mutant, Status.NO_COVERAGE, emptyList(), 0, 0, 0, 0)
        val started = System.nanoTime()
        val killers = mutableListOf<String>()
        var testMillis = 0L
        var testsRun = 0
        var status = Status.SURVIVED
        KgeneState.active = mutant.id
        try {
            for (test in covering) {
                testsRun++
                val outcome = runOne(test, timeoutMillis = maxOf(options.timeoutFloorMillis, test.millis * options.timeoutFactor))
                testMillis += outcome.millis
                if (outcome.timedOut) {
                    status = Status.TIMED_OUT
                    killers += test.name
                    break
                }
                if (outcome.failed) {
                    status = Status.KILLED
                    killers += test.name
                    if (!options.fullMatrix) break
                }
            }
        } finally {
            KgeneState.active = -1
        }
        return MutantResult(mutant, status, killers, covering.size, testsRun, (System.nanoTime() - started) / 1_000_000, testMillis)
    }

    private class Outcome(val failed: Boolean, val timedOut: Boolean, val millis: Long)

    private fun runOne(test: TestInfo, timeoutMillis: Long): Outcome {
        val listener = object : TestExecutionListener {
            var failed = false
            var millis = 0L
            private var start = 0L
            override fun executionStarted(identifier: TestIdentifier) {
                if (identifier.isTest) start = System.nanoTime()
            }
            override fun executionFinished(identifier: TestIdentifier, result: TestExecutionResult) {
                if (result.status == TestExecutionResult.Status.FAILED) failed = true
                if (identifier.isTest) millis = (System.nanoTime() - start) / 1_000_000
            }
        }
        val request = LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectUniqueId(test.uniqueId)).build()
        val currentLauncher = launcher
        val future = executor.submit { currentLauncher.execute(request, listener) }
        return try {
            future.get(timeoutMillis, TimeUnit.MILLISECONDS)
            Outcome(listener.failed, false, listener.millis)
        } catch (e: TimeoutException) {
            future.cancel(true)
            executor.shutdownNow()
            executor = Executors.newSingleThreadExecutor(::daemon)
            launcher = LauncherFactory.create()
            Outcome(true, true, timeoutMillis)
        }
    }

    fun shutdown() = executor.shutdownNow()

    private fun daemon(runnable: Runnable) = Thread(runnable, "kgene-test").apply { isDaemon = true }
}
