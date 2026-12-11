package com.infinum.kgene.runner

import kotlin.system.exitProcess
import org.junit.platform.commons.PreconditionViolationException
import org.junit.platform.engine.discovery.ClassNameFilter
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.Launcher
import org.junit.platform.launcher.LauncherDiscoveryRequest
import org.junit.platform.launcher.TestPlan
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory

internal const val NO_ENGINE_MESSAGE = "kgene: no JUnit Platform engine found on the test classpath"

internal const val EXIT_NO_ENGINE = 2

fun main(args: Array<String>) {
    exitProcess(run(parseOptions(args)))
}

internal fun discoverOrNull(launcher: Launcher, request: LauncherDiscoveryRequest): TestPlan? =
    try {
        launcher.discover(request).takeUnless { it.roots.isEmpty() }
    } catch (_: PreconditionViolationException) {
        null
    }

internal fun baselineOrNull(plan: TestPlan?, mutantIds: Set<Int>, launcher: Launcher): Baseline? =
    when {
        plan != null -> BaselineRecorder(plan, mutantIds).run(launcher)
        mutantIds.isEmpty() -> Baseline(emptyList())
        else -> null
    }

internal fun run(options: Options): Int {
    val timings = Timings()
    val mutants = timings.measure("read manifest") { Manifest.read(options.manifest, options.projectDir, options.operators) }
    val launcher = LauncherFactory.create()

    val plan = timings.measure("discover tests") {
        discoverOrNull(
            launcher,
            LauncherDiscoveryRequestBuilder.request()
                .selectors(DiscoverySelectors.selectClasspathRoots(options.testRoots.map { it.toPath() }.toSet()))
                .filters(ClassNameFilter.includeClassNamePatterns(options.classPattern))
                .build(),
        )
    }
    val mutantIds = mutants.mutants.mapTo(mutableSetOf(), MutantInfo::id)
    val baseline = timings.measure("baseline run with coverage") { baselineOrNull(plan, mutantIds, launcher) }
    if (baseline == null) {
        System.err.println(NO_ENGINE_MESSAGE)
        return EXIT_NO_ENGINE
    }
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
    return 0
}

internal class Timings {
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
