package com.infinum.kgene.gradle

import com.autonomousapps.kit.GradleBuilder.build
import com.autonomousapps.kit.GradleBuilder.buildAndFail
import com.autonomousapps.kit.Source
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.kotlin.compiler.plugin.devkit.test.assertOutputContains
import org.jetbrains.kotlin.compiler.plugin.devkit.test.source as devKitSource
import org.junit.Test

class KgenePluginTest {
    @Test
    fun noFlagMeansNoMutation() {
        val project = KgeneProject().gradleProject
        val result = build(project.rootDir, "build", "tasks", "--all", "dependencies", "--configuration", "runtimeClasspath")

        assertFalse("kgeneRun" in result.output)
        assertFalse("kgene-runtime" in result.output)
        assertFalse(project.rootDir.calculatorClass().callsKgeneCheck())
    }

    @Test
    fun flagRunsMutationAndWritesReports() {
        val project = KgeneProject().gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        assertTrue(project.rootDir.calculatorClass().callsKgeneCheck())
        assertContains(project.rootDir.kgeneReport().readText(), MUTANTS_PRESENT)
        assertContains(project.rootDir.combinedReport().readText(), "\"modules\":[{\"path\":\":\",\"target\":null,\"status\":\"COMPLETED\"")
    }

    @Test
    fun combinedReportSumsEveryModule() {
        val project = KgeneProject().dependentModuleProject()
        val result = build(project.rootDir, "kgeneRun", "-Pkgene=:a,:b")

        val a = project.rootDir.resolve("a").reportedCounts()
        val b = project.rootDir.resolve("b").reportedCounts()
        val combined = project.rootDir.combinedReport().readText()
        assertEquals(listOf(":a", ":b"), Regex("\"path\":\"([^\"]+)\"").findAll(combined).map { it.groupValues[1] }.toList())
        val totals = Regex("^\\{\"score\":[^,]+,\"coveredScore\":[^,]+,\"counts\":\\{\"mutants\":(\\d+),\"KILLED\":(\\d+),\"SURVIVED\":(\\d+)," +
            "\"TIMED_OUT\":(\\d+),\"NO_COVERAGE\":(\\d+),").find(combined)!!.groupValues.drop(1).map(String::toInt)
        val sum = { status: String -> a.getValue(status) + b.getValue(status) }
        assertEquals(listOf(a.values.sum() + b.values.sum(), sum("KILLED"), sum("SURVIVED"), sum("TIMED_OUT"), sum("NO_COVERAGE")), totals)
        assertTrue(totals[0] > 0)
        val html = project.rootDir.combinedReport("html").readText()
        assertContains(html, "<a href=\"../../../a/build/kgene/report/kgene-report.html\">:a</a>")
        assertContains(html, "<a href=\"../../../b/build/kgene/report/kgene-report.html\">:b</a>")
        assertContains(project.rootDir.combinedReport("md").readText(), "| [:b](../../../b/build/kgene/report/kgene-report.html) |")
        result.assertOutputContains("kgene: combined score")
    }

    @Test
    fun combinedReportLeavesOutModulesOfEarlierRuns() {
        val project = KgeneProject().dependentModuleProject()
        build(project.rootDir, "kgeneRun", "-Pkgene=:a,:b")
        build(project.rootDir, "kgeneRun", "-Pkgene=:a")

        assertTrue(project.rootDir.resolve("b").kgeneReport().isFile)
        val combined = project.rootDir.combinedReport().readText()
        assertContains(combined, "\"path\":\":a\"")
        assertFalse("\":b\"" in combined)
    }

    @Test
    fun combinedReportListsFailedAndSkippedModules() {
        val project = KgeneProject().failingModuleProject()
        buildAndFail(project.rootDir, "kgeneRun", "-Pkgene=:a,:b,:c", "--continue")

        val combined = project.rootDir.combinedReport().readText()
        assertContains(combined, "{\"path\":\":a\",\"target\":null,\"status\":\"COMPLETED\"")
        assertContains(
            combined,
            "{\"path\":\":b\",\"target\":null,\"status\":\"FAILED\",\"reportPath\":null,\"message\":\"kgene: no JUnit Platform engine found on the test classpath\"}",
        )
        assertContains(combined, "{\"path\":\":c\",\"target\":null,\"status\":\"SKIPPED\",\"reportPath\":null,\"message\":\"does not apply K-Gene\"}")
    }

    @Test
    fun combinedReportDropsReportsOfModulesThatFailThisTime() {
        val project = KgeneProject().dependentModuleProject()
        build(project.rootDir, "kgeneRun", "-Pkgene=:a,:b")
        assertTrue(project.rootDir.resolve("b").kgeneReport().isFile)
        project.rootDir.resolve("b/src/main/kotlin/test/Doubler.kt").writeText("package test\n\nclass Doubler {\n")
        buildAndFail(project.rootDir, "kgeneRun", "-Pkgene=:a,:b", "--continue")

        val combined = project.rootDir.combinedReport().readText()
        assertContains(combined, "{\"path\":\":a\",\"target\":null,\"status\":\"COMPLETED\"")
        assertContains(combined, "{\"path\":\":b\",\"target\":null,\"status\":\"FAILED\",\"reportPath\":null,")
    }

    @Test
    fun combinedReportSkipsModulesWithoutJvmTarget() {
        val project = KgeneProject().nonJvmModuleProject()
        build(project.rootDir, "kgeneRun", "-Pkgene=:a,:web")

        val combined = project.rootDir.combinedReport().readText()
        assertContains(combined, "{\"path\":\":a\",\"target\":null,\"status\":\"COMPLETED\"")
        assertContains(combined, "{\"path\":\":web\",\"target\":null,\"status\":\"SKIPPED\",\"reportPath\":null,\"message\":\"no JVM target\"}")
    }

    @Test
    fun combinedReportWithConfigurationCache() {
        val project = KgeneProject(readOnlyConfigurationCache = false).dependentModuleProject()
        build(project.rootDir, "kgeneRun", "-Pkgene=:a,:b", "--configuration-cache")
        project.rootDir.resolve("build/kgene/combined").deleteRecursively()
        project.rootDir.resolve("b/build/kgene/report").deleteRecursively()
        val second = build(project.rootDir, "kgeneRun", "-Pkgene=:a,:b", "--configuration-cache")

        second.assertOutputContains("Reusing configuration cache")
        val combined = project.rootDir.combinedReport().readText()
        assertContains(combined, "\"path\":\":a\"")
        assertContains(combined, "\"path\":\":b\",\"target\":null,\"status\":\"COMPLETED\"")
    }

    @Test
    fun moduleListSkipsOtherModules() {
        val project = KgeneProject().moduleProject(":a", ":b")
        val result = build(project.rootDir, "tasks", "--all", "-Pkgene=:a")

        assertTrue("a:kgeneRun" in result.output)
        assertFalse("b:kgeneRun" in result.output)
        assertTrue("b:kgeneRun" in build(project.rootDir, "tasks", "--all", "-Pkgene").output)
    }

    @Test
    fun dependentModulesKeepTheirMutantsApart() {
        val project = KgeneProject().dependentModuleProject()
        build(project.rootDir, ":a:kgeneRun", ":b:kgeneRun", "-Pkgene=:a,:b")

        val a = project.rootDir.resolve("a")
        val b = project.rootDir.resolve("b")
        assertTrue(a.kgeneManifestIds().isNotEmpty())
        assertTrue(b.kgeneManifestIds().isNotEmpty())
        assertEquals(emptySet(), a.kgeneManifestIds() intersect b.kgeneManifestIds())
        val bReport = b.kgeneReport().readText()
        assertContains(bReport, "\"counts\":{\"KILLED\":0,\"SURVIVED\":0,")
        assertContains(bReport, "\"reaches\":0,")
        assertFalse(Regex("\"reaches\":[1-9]").containsMatchIn(bReport))
    }

    @Test
    fun invalidTimeoutFloorNamesTheProperty() {
        val project = KgeneProject().gradleProject
        val result = buildAndFail(project.rootDir, "kgeneRun", "-Pkgene", "-Pkgene.timeoutFloor=soon")

        result.assertOutputContains("-Pkgene.timeoutFloor must be a whole number of milliseconds, but was 'soon'.")
    }

    @Test
    fun configurationCacheReused() {
        val project = KgeneProject(readOnlyConfigurationCache = false).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene", "--configuration-cache")
        val second = build(project.rootDir, "kgeneRun", "-Pkgene", "--configuration-cache")

        second.assertOutputContains("Reusing configuration cache")
    }

    @Test
    fun kmpCustomNamedJvmTarget() {
        val project = KgeneProject(multiplatform = true, jvmTargets = listOf("desktop")).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        assertTrue(project.rootDir.calculatorClass(target = "desktop").callsKgeneCheck())
        assertContains(project.rootDir.kgeneReport().readText(), MUTANTS_PRESENT)
    }

    @Test
    fun testSourceSetThatRecompilesMainSourcesStillRecordsCoverage() {
        val project = KgeneProject(multiplatform = true, extraBuildScript = TEST_DEPENDS_ON_MAIN).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        val report = project.rootDir.kgeneReport().readText()
        assertTrue(Regex("\"reaches\":[1-9]").containsMatchIn(report), report)
        assertFalse("\"KILLED\":0," in report, report)
    }

    @Test
    fun testSourceDirectoryThatRecompilesMainSourcesStillRecordsCoverage() {
        val project = KgeneProject(extraBuildScript = TEST_COMPILES_MAIN_DIRECTORY).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        val report = project.rootDir.kgeneReport().readText()
        assertTrue(Regex("\"reaches\":[1-9]").containsMatchIn(report), report)
        assertFalse("\"KILLED\":0," in report, report)
    }

    @Test
    fun testResourcesKeepPrecedenceWhenTestsRecompileMainSources() {
        val project = KgeneProject(
            multiplatform = true,
            extraBuildScript = TEST_DEPENDS_ON_MAIN,
            extraSources = listOf(GREETING_TEST),
        ).gradleProject
        project.rootDir.resolve("src/jvmMain/resources/greeting.txt").apply { parentFile.mkdirs() }.writeText("main")
        project.rootDir.resolve("src/jvmTest/resources/greeting.txt").apply { parentFile.mkdirs() }.writeText("test")
        build(project.rootDir, "kgeneRun", "-Pkgene")

        val report = project.rootDir.kgeneReport().readText()
        assertContains(report, "\"baselineFailing\":[]")
        assertContains(report, "GreetingTest.readsTheTestResource()")
    }

    @Test
    fun extensionOptsIntoMutatingGeneratedSources() {
        val project = KgeneProject(extraBuildScript = GENERATED_SOURCE_DIR + "kgene { mutateGenerated.set(true) }\n").gradleProject
        project.rootDir.resolve("build/generated/order/test/OrderMapper.kt").apply { parentFile.mkdirs() }.writeText(ORDER_MAPPER)
        build(project.rootDir, "kgeneRun", "-Pkgene")

        assertEquals(setOf("Calculator.kt", "OrderMapper.kt"), project.rootDir.kgeneManifestRows().map { File(it[1]).name }.toSet())
    }

    @Test
    fun generatedSourcesAreNotMutatedUnlessAskedFor() {
        val project = KgeneProject(extraBuildScript = GENERATED_SOURCE_DIR).gradleProject
        project.rootDir.resolve("build/generated/order/test/OrderMapper.kt").apply { parentFile.mkdirs() }.writeText(ORDER_MAPPER)

        build(project.rootDir, "kgeneRun", "-Pkgene")
        assertEquals(setOf("Calculator.kt"), project.rootDir.kgeneManifestRows().map { File(it[1]).name }.toSet())

        build(project.rootDir, "kgeneRun", "-Pkgene", "-Pkgene.mutateGenerated")
        assertEquals(setOf("Calculator.kt", "OrderMapper.kt"), project.rootDir.kgeneManifestRows().map { File(it[1]).name }.toSet())
    }

    @Test
    fun kotlin21Fails() {
        val project = KgeneProject(kotlinVersion = "2.1.21").gradleProject
        val result = buildAndFail(project.rootDir, "build", "-Pkgene")

        result.assertOutputContains("2.2.0")
    }

    @Test
    fun kotlin21WithoutFlagBuilds() {
        val project = KgeneProject(kotlinVersion = "2.1.21").gradleProject
        build(project.rootDir, "build")

        assertFalse(project.rootDir.calculatorClass().callsKgeneCheck())
    }

    @Test
    fun changedSourceKeepsEveryMutantInTheManifest() {
        val project = KgeneProject(extraSources = listOf(scaler(2))).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")
        project.rootDir.resolve("src/main/kotlin/test/Scaler.kt").writeText(scaler(3).source)
        build(project.rootDir, "kgeneRun", "-Pkgene")

        val rows = project.rootDir.kgeneManifestRows()
        assertEquals(setOf("Calculator.kt", "Scaler.kt"), rows.map { File(it[1]).name }.toSet())
        assertEquals(rows.size, rows.map { it[0] }.toSet().size)
    }

    @Test
    fun customSourcesProvideReplacementFunctions() {
        val replacement = devKitSource("fun plusOne(value: Int): Int = value + 1", packageName = "test.kgene", sourceSet = "kgene")
        val project = KgeneProject(extraSources = listOf(replacement)).gradleProject
        project.rootDir.resolve("kgene-mutants.json").writeText(PLUS_ONE_RULE)
        build(project.rootDir, "kgeneRun", "-Pkgene")

        assertTrue("CUSTOM" in project.rootDir.reportedOperators())
    }

    @Test
    fun excludeAnnotationsSkipsAnnotatedFunctions() {
        val skipped = devKitSource("annotation class Skip\n\nclass Tripler {\n    @Skip\n    fun triple(value: Int): Int = value * 3\n}")
        val project = KgeneProject(extraSources = listOf(skipped), extraBuildScript = "kgene { excludeAnnotations.add(\"test\\\\.Skip\") }\n").gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        val functions = project.rootDir.kgeneManifestRows().map { it[3] }
        assertTrue(functions.any { it.endsWith("Calculator.add") })
        assertFalse(functions.any { it.endsWith("Tripler.triple") })
    }

    @Test
    fun propertyOverridesExtension() {
        val project = KgeneProject(extraBuildScript = "kgene { operators.set(\"RETURN_VALUE\") }\n").gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene", "-Pkgene.operators=MATH")

        assertEquals(setOf("MATH"), project.rootDir.reportedOperators())
    }

    @Test
    fun noJunitPlatformFails() {
        val project = KgeneProject(testFramework = TestFramework.JUNIT4).gradleProject
        val result = buildAndFail(project.rootDir, "kgeneRun", "-Pkgene")

        result.assertOutputContains("kgene: no JUnit Platform engine found on the test classpath")
    }

    @Test
    fun kmpJvmTargetSupported() {
        val project = KgeneProject(multiplatform = true).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene")

        assertTrue(project.rootDir.calculatorClass(target = "jvm").callsKgeneCheck())
        assertContains(project.rootDir.kgeneReport().readText(), MUTANTS_PRESENT)
    }
}

private fun scaler(factor: Int): Source = devKitSource("class Scaler {\n    fun scale(value: Int): Int = value * $factor\n}")

private val TEST_DEPENDS_ON_MAIN =
    """
    kotlin { sourceSets.matching { it.name == "jvmTest" }.configureEach { dependsOn(sourceSets.getByName("jvmMain")) } }

    """.trimIndent()

private val TEST_COMPILES_MAIN_DIRECTORY =
    """
    kotlin { sourceSets.named("test") { kotlin.srcDir("src/main/kotlin") } }

    """.trimIndent()

private val GREETING_TEST =
    devKitSource(
        """
        class GreetingTest {
            @Test
            fun readsTheTestResource() {
                assertEquals("test", checkNotNull(GreetingTest::class.java.getResource("/greeting.txt")).readText().trim())
            }
        }
        """,
        sourceSet = "jvmTest",
        imports = listOf("org.junit.jupiter.api.Test", "org.junit.jupiter.api.Assertions.assertEquals"),
    )

private val GENERATED_SOURCE_DIR =
    """
    kotlin { sourceSets.named("main") { kotlin.srcDir("build/generated/order") } }

    """.trimIndent()

private val ORDER_MAPPER =
    """
    package test

    fun mappedTotal(amount: Int): Int = amount * 2
    """.trimIndent()

internal val PLUS_ONE_RULE =
    """
    {
      "mutants": [
        {
          "name": "Sum one higher",
          "description": "The sum must be exact.",
          "target": { "class": "Calculator", "function": "add" },
          "action": "wrapReturn",
          "with": "test.kgene.plusOne"
        }
      ]
    }
    """.trimIndent()
