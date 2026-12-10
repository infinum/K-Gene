package com.infinum.kgene.runner

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class RunnerEndToEndTest {
    private val dir = createTempDirectory("kgene-e2e").toFile()

    private fun options(testRoots: List<File>): Options {
        val manifest = File(dir, "manifest.tsv").apply {
            writeText("#pluginMillis=1\n0\t${dir}/Calculator.kt\t6\tcom.infinum.kgene.runner.fixture.Calculator.add\tArithmetic\t+ to -\th0\ta + b\t\n")
        }
        return Options(manifest, File(dir, "report"), dir, "fixture", testRoots, ".*", false, 10, 2_000, null)
    }

    @Test
    fun killsTheMutantAndExcludesTheFailingBaselineTest() {
        val fixtureClasses = System.getProperty("kgene.fixture.classes").split(File.pathSeparator).map(::File)

        val exit = run(options(fixtureClasses))

        assertEquals(0, exit)
        val json = File(dir, "report/kgene-report.json").readText()
        assertContains(json, "\"KILLED\":1")
        assertContains(json, "\"baselineFailing\":[\"CalculatorTests.alwaysFails()\"]")
        assertContains(json, "\"coveringTests\":2")
        assertFalse(json.contains("\"killedBy\":[\"CalculatorTests.alwaysFails()\"]"))
        assertContains(json, "\"killedBy\":[\"CalculatorTests.killsTheMutant()\"]")
    }
}
