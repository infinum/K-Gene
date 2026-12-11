package com.infinum.kgene.runner

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import org.junit.platform.engine.discovery.DiscoverySelectors
import org.junit.platform.launcher.core.LauncherConfig
import org.junit.platform.launcher.core.LauncherDiscoveryRequestBuilder
import org.junit.platform.launcher.core.LauncherFactory

class RunnerEndToEndTest {
    private val dir = createTempDirectory("kgene-e2e").toFile()

    private val addMutant = "0\t${dir}/Calculator.kt\t6\tcom.infinum.kgene.runner.fixture.Calculator.add\tArithmetic\t+ to -\th0\ta + b\t\n"

    private fun crasherMutant(id: Int) =
        "$id\t${dir}/Crasher.kt\t7\tcom.infinum.kgene.runner.fixture.Crasher.allocate\tRETURN_VALUE\tcrash\th$id\tsize\t\n"

    private fun options(testRoots: List<File>, mutants: String = addMutant): Options {
        val manifest = File(dir, "manifest.tsv").apply { writeText("#pluginMillis=1\n$mutants") }
        return Options(manifest, File(dir, "report"), dir, "fixture", testRoots, ".*", false, 10, 2_000, null)
    }

    private val fixtureClasses get() = System.getProperty("kgene.fixture.classes").split(File.pathSeparator).map(::File)

    @Test
    fun aMutantThatCrashesTheTestJvmIsKilledAndTheRunContinues() {
        val exit = run(options(fixtureClasses, crasherMutant(1) + crasherMutant(2) + addMutant))

        assertEquals(0, exit)
        val json = File(dir, "report/kgene-report.json").readText()
        assertContains(json, "\"KILLED\":3")
        assertContains(json, "\"id\":1,")
        assertContains(json, "\"killedBy\":[\"CrasherTests.allocatesTheRequestedSize()\"],\"killedByError\":\"OutOfMemoryError\"")
        assertContains(json, "\"killedBy\":[\"CrasherTests.allocatesTheRequestedSize()\"],\"killedByError\":\"StackOverflowError\"")
        assertContains(json, "\"killedBy\":[\"CalculatorTests.killsTheMutant()\"],\"killedByError\":null")
    }

    @Test
    fun killsTheMutantAndExcludesTheFailingBaselineTest() {
        val exit = run(options(fixtureClasses))

        assertEquals(0, exit)
        val json = File(dir, "report/kgene-report.json").readText()
        assertContains(json, "\"KILLED\":1")
        assertContains(json, "\"baselineFailing\":[\"CalculatorTests.alwaysFails()\"]")
        assertContains(json, "\"coveringTests\":2")
        assertFalse(json.contains("\"killedBy\":[\"CalculatorTests.alwaysFails()\"]"))
        assertContains(json, "\"killedBy\":[\"CalculatorTests.killsTheMutant()\"]")
    }

    @Test
    fun coverageCountsOnlyTheMutantsOfThisManifest() {
        run(options(fixtureClasses))

        val json = File(dir, "report/kgene-report.json").readText()
        assertContains(json, "{\"name\":\"CrasherTests.allocatesTheRequestedSize()\",")
        assertFalse(Regex("\"name\":\"CrasherTests[^}]*\"reaches\":[1-9]").containsMatchIn(json))
    }

    private fun request() =
        LauncherDiscoveryRequestBuilder.request().selectors(DiscoverySelectors.selectClasspathRoots(setOf(dir.toPath()))).build()

    @Test
    fun engineLessDiscoveryIsReportedAsNoEngine() {
        val launcher = LauncherFactory.create(LauncherConfig.builder().enableTestEngineAutoRegistration(false).build())

        assertNull(discoverOrNull(launcher, request()))
        assertEquals("kgene: no JUnit Platform engine found on the test classpath", NO_ENGINE_MESSAGE)
        assertEquals(2, EXIT_NO_ENGINE)
    }

    @Test
    fun withoutMutantsNoEngineIsNeeded() {
        val launcher = LauncherFactory.create(LauncherConfig.builder().enableTestEngineAutoRegistration(false).build())

        assertEquals(emptyList(), baselineOrNull(plan = null, mutantIds = emptySet(), launcher = launcher)?.tests)
        assertNull(baselineOrNull(plan = null, mutantIds = setOf(0), launcher = launcher))
    }

    @Test
    fun anEmptyManifestWritesAReportWithoutMutants() {
        val exit = run(options(fixtureClasses, mutants = ""))

        assertEquals(0, exit)
        assertContains(File(dir, "report/kgene-report.json").readText(), "\"mutants\":[]")
    }

    @Test
    fun jupiterOnTheClasspathCountsAsAnEngine() {
        assertNotNull(discoverOrNull(LauncherFactory.create(), request()))
    }
}
