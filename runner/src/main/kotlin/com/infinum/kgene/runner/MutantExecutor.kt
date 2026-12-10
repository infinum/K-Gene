package com.infinum.kgene.runner

import com.infinum.kgene.runtime.KgeneState
import org.junit.platform.engine.TestExecutionResult
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.Launcher
import org.junit.platform.launcher.TestExecutionListener
import org.junit.platform.launcher.TestIdentifier
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

internal enum class Status { KILLED, SURVIVED, NO_COVERAGE, TIMED_OUT }

internal class MutantResult(
    val mutant: MutantInfo,
    val status: Status,
    val killedBy: List<String>,
    val coveringTests: Int,
    val testsRun: Int,
    val wallMillis: Long,
    val testMillis: Long,
)

internal class MutantExecutor(private val options: Options) {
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
