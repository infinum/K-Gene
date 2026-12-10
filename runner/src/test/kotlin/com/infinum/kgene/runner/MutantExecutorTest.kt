package com.infinum.kgene.runner

import java.io.File
import java.lang.reflect.Proxy
import java.util.concurrent.ExecutionException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull
import org.junit.platform.launcher.Launcher

class MutantExecutorTest {
    private val mutant = MutantInfo(5, "Calculator.kt", 1, "add", "MATH", "+ to -", "h", "a + b", "")
    private val baseline = Baseline(listOf(TestInfo("[engine:fake]", "FakeTest.covers()", 1, true, setOf(5))))
    private val options = Options(File("m"), File("r"), File("."), "fake", emptyList(), ".*", false, 10, 2_000, null)

    private fun launcherThrowing(error: Throwable): Launcher =
        Proxy.newProxyInstance(Launcher::class.java.classLoader, arrayOf(Launcher::class.java)) { _, method, _ ->
            if (method.name == "execute") throw error else null
        } as Launcher

    private fun runWith(error: Throwable): MutantResult {
        val executor = MutantExecutor(options) { launcherThrowing(error) }
        try {
            return executor.run(mutant, baseline)
        } finally {
            executor.shutdown()
        }
    }

    @Test
    fun aVirtualMachineErrorFromTheLauncherIsACrashKill() {
        val result = runWith(StackOverflowError())

        assertEquals(Status.KILLED, result.status)
        assertEquals("StackOverflowError", result.killedByError)
    }

    @Test
    fun anAssertionErrorFromTheLauncherIsRethrownNotCountedAsACrash() {
        val failure = assertFailsWith<ExecutionException> { runWith(AssertionError("launcher bug")) }

        assertIs<AssertionError>(failure.cause)
    }

    @Test
    fun aRuntimeExceptionFromTheLauncherIsRethrown() {
        val failure = assertFailsWith<ExecutionException> { runWith(IllegalStateException("launcher bug")) }

        assertIs<IllegalStateException>(failure.cause)
    }

    @Test
    fun aFailingAssertionInATestIsARegularKill() {
        val options = Options(File("m"), File("r"), File("."), "fixture", emptyList(), ".*", false, 10, 2_000, null)
        val calculator = MutantInfo(0, "Calculator.kt", 1, "add", "MATH", "+ to -", "h", "a + b", "")
        val killer = TestInfo(
            "[engine:junit-jupiter]/[class:com.infinum.kgene.runner.fixture.CalculatorTests]/[method:killsTheMutant()]",
            "CalculatorTests.killsTheMutant()",
            1,
            true,
            setOf(0),
        )
        val executor = MutantExecutor(options)
        val result = try {
            executor.run(calculator, Baseline(listOf(killer)))
        } finally {
            executor.shutdown()
        }

        assertEquals(Status.KILLED, result.status)
        assertNull(result.killedByError)
    }
}
