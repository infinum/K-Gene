package com.infinum.kgene.runner

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals

class ReportJsonTest {
    private val dir = createTempDirectory("kgene-report").toFile()

    private fun mutant(id: Int, note: String = "") =
        MutantInfo(id, "src/A.kt", id + 1, "demo.f", "Arithmetic", "+ to -", "h$id", "a + b", note)

    private fun result(id: Int, status: Status, note: String = "") =
        MutantResult(mutant(id, note), status, if (status == Status.KILLED) listOf("t") else emptyList(), null, 1, 1, 5, 4)

    private fun writeReport(): String {
        val options = Options(File(dir, "m"), dir, dir, "app", emptyList(), ".*", false, 10, 2_000, null)
        val mutants = Manifest(listOf(mutant(0), mutant(1), mutant(2), mutant(3)), 9, listOf(RuleInfo("noop", "d", "removeCall", 5)))
        val results = listOf(
            result(0, Status.KILLED),
            result(1, Status.KILLED),
            result(2, Status.SURVIVED, note = "careful"),
            result(3, Status.NO_COVERAGE),
        )
        val baseline = Baseline(listOf(TestInfo("u", "T.t", 3, true, setOf(0, 1, 2))))
        Report(options, mutants, baseline, results, Timings()).write()
        return File(dir, "kgene-report.json").readText()
    }

    @Test
    fun jsonCarriesScoreCountsRulesAndNotes() {
        val json = writeReport()

        assertContains(json, "\"score\":0.5,")
        assertContains(json, "\"KILLED\":2")
        assertContains(json, "\"SURVIVED\":1")
        assertContains(json, "\"NO_COVERAGE\":1")
        assertContains(json, "\"sites\":5")
        assertContains(json, "\"note\":\"careful\"")
        assertEquals(true, File(dir, "kgene-report.html").readText().contains("\"score\":0.5"))
        assertContains(File(dir, "kgene-report.md").readText(), "| Score on covered code | 66.7% (2 / 3) |")
        assertContains(File(dir, "kgene-report.md").readText(), "**50.0%** (2 / 4)")
        assertEquals(true, File(dir, "kgene-report.md").isFile)
    }
}
