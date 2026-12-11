package com.infinum.kgene.gradle

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class CombinedReportTest {
    private fun counts(killed: Int, survived: Int, timedOut: Int, noCoverage: Int, killedByError: Int = 0, tests: Int = 3, runtime: Long = 100) =
        ModuleCounts(killed, survived, timedOut, noCoverage, killedByError, tests, runtime)

    private val root = File("/work")
    private val output = File(root, "build/kgene/combined")

    private fun reportDir(module: String) = File(root, "$module/build/kgene/report")

    private val orders = ModuleResult(":orders", null, reportDir("orders"), ModuleStatus.COMPLETED, counts(6, 2, 1, 1, killedByError = 1))
    private val invoices = ModuleResult(":invoices", null, reportDir("invoices"), ModuleStatus.COMPLETED, counts(3, 1, 0, 4, tests = 5, runtime = 250))
    private val broken =
        ModuleResult(":broken", null, reportDir("broken"), ModuleStatus.FAILED, null, "kgene: no JUnit Platform engine found on the test classpath")
    private val web = ModuleResult(":web", null, null, ModuleStatus.SKIPPED, null, "no JVM target")

    private fun report(vararg modules: ModuleResult) = CombinedReport(modules.toList(), root, output)

    @Test
    fun readsCountsFromAModuleReport() {
        val json =
            """
            {"module":":orders","fullMatrix":false,"score":0.7,
             "counts":{"KILLED":6,"SURVIVED":2,"NO_COVERAGE":1,"TIMED_OUT":1},
             "timingsMillis":{"compilerPlugin":40,"read manifest":5,"discover tests":10,"baseline run with coverage":20,"mutant runs":65},
             "tests":[{"name":"a","millis":1},{"name":"b","millis":2}],
             "sources":{"src/A.kt":"val text = \"{\\\"KILLED\\\":99}\""},
             "mutants":[{"id":1,"status":"KILLED","killedByError":"java.lang.StackOverflowError"},{"id":2,"status":"KILLED","killedByError":null}]}
            """.trimIndent()

        assertEquals(ModuleCounts(6, 2, 1, 1, 1, 2, 100), readModuleCounts(json))
    }

    @Test
    fun totalsAreTheSumsOfCompletedModules() {
        val report = report(orders, invoices, broken, web)

        assertEquals(ModuleCounts(9, 3, 1, 5, 1, 8, 350), report.totals)
        assertEquals(18, report.totals.mutants)
        assertEquals(10, report.totals.detected)
        assertEquals(13, report.totals.covered)
    }

    @Test
    fun modulesAreSortedByPathThenTarget() {
        val desktop = orders.copy(target = "desktop")
        val report = report(web, desktop, orders, invoices, broken)

        assertEquals(
            listOf(":broken", ":invoices", ":orders", ":orders (desktop)", ":web"),
            report.modules.map(ModuleResult::label),
        )
    }

    @Test
    fun markdownHasTotalsAndOneRowPerModule() {
        val markdown = report(orders, invoices, broken, web).markdown()

        assertContains(markdown, "| Mutation score | **55.6%** (10 / 18) |")
        assertContains(markdown, "| Score on covered code | 76.9% (10 / 13) |")
        assertContains(markdown, "| Killed by a JVM error | 1 |")
        assertContains(markdown, "| [:invoices](../../../invoices/build/kgene/report/kgene-report.html) | 37.5% | 75.0% | 8 | 1 | 4 | 250 |")
        assertContains(markdown, "| [:orders](../../../orders/build/kgene/report/kgene-report.html) | 70.0% | 77.8% | 10 | 2 | 1 | 100 |")
        assertContains(markdown, "- :broken: kgene: no JUnit Platform engine found on the test classpath")
        assertContains(markdown, "- :web: no JVM target")
    }

    @Test
    fun htmlLinksEveryModuleReport() {
        val html = report(orders, invoices, broken, web).html()

        assertContains(html, "<a href=\"../../../orders/build/kgene/report/kgene-report.html\">:orders</a>")
        assertContains(html, "<a href=\"../../../invoices/build/kgene/report/kgene-report.html\">:invoices</a>")
        assertContains(html, "55.6%")
        assertContains(html, "kgene: no JUnit Platform engine found on the test classpath")
        assertFalse("<script" in html)
    }

    @Test
    fun htmlEscapesMessages() {
        val html = report(broken.copy(message = "<b>&</b>")).html()

        assertContains(html, "&lt;b&gt;&amp;&lt;/b&gt;")
    }

    @Test
    fun jsonHasTotalsAndModules() {
        val json = report(orders, invoices, broken, web).json()

        assertContains(json, "\"score\":0.5555555555555556,")
        assertContains(json, "\"coveredScore\":0.7692307692307693,")
        assertContains(json, "\"counts\":{\"mutants\":18,\"KILLED\":9,\"SURVIVED\":3,\"TIMED_OUT\":1,\"NO_COVERAGE\":5,\"killedByError\":1},")
        assertContains(json, "\"tests\":8,\"runtimeMillis\":350,")
        assertContains(
            json,
            "{\"path\":\":orders\",\"target\":null,\"status\":\"COMPLETED\",\"reportPath\":\"orders/build/kgene/report/kgene-report.json\"," +
                "\"score\":0.7,\"coveredScore\":0.7777777777777778,",
        )
        assertContains(json, "{\"path\":\":broken\",\"target\":null,\"status\":\"FAILED\",\"reportPath\":null,\"message\":\"kgene: no JUnit Platform engine found on the test classpath\"}")
        assertContains(json, "{\"path\":\":web\",\"target\":null,\"status\":\"SKIPPED\",\"reportPath\":null,\"message\":\"no JVM target\"}")
    }

    @Test
    fun emptyRunHasNoScore() {
        val report = report(web)

        assertContains(report.markdown(), "| Mutation score | **n/a** (0 / 0) |")
        assertContains(report.json(), "\"score\":0.0,")
    }

    @Test
    fun writesAllThreeFiles() {
        val dir = createTempDirectory("kgene-combined").toFile()
        CombinedReport(listOf(orders), root, dir).write()

        assertEquals(setOf("kgene-report.html", "kgene-report.json", "kgene-report.md"), dir.list()!!.toSet())
        assertContains(File(dir, "kgene-report.json").readText(), "\"path\":\":orders\"")
    }

    @Test
    fun errorSummaryPrefersTheRunnerMessage() {
        val stderr = "warming up\nkgene: no JUnit Platform engine found on the test classpath\n"

        assertEquals("kgene: no JUnit Platform engine found on the test classpath", errorSummary(stderr, "Process finished with exit value 2"))
        assertEquals(
            "Exception in thread \"main\" java.lang.IllegalStateException: broken manifest",
            errorSummary("Exception in thread \"main\" java.lang.IllegalStateException: broken manifest\n\tat a.b(C.kt:1)\n", "exit 1"),
        )
        assertEquals("exit 1", errorSummary("", "exit 1"))
        assertNull(errorSummary("", null))
    }
}
