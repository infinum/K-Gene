package com.infinum.kgene.gradle

import com.autonomousapps.kit.GradleBuilder.build
import java.io.File
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.kotlin.compiler.plugin.devkit.test.TEST_COMPILER_VERSION
import org.jetbrains.kotlin.compiler.plugin.devkit.test.source as devKitSource
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test

class KgeneAndroidTest {
    @Before
    fun requireAndroidSdk() {
        assumeTrue(
            "The Android Gradle plugin brings its own Kotlin, so the newest Kotlin version is enough",
            "$TEST_COMPILER_VERSION" == System.getProperty("kgene.test.latest-kotlin-version"),
        )
        assumeTrue("Needs an Android SDK in ANDROID_HOME", System.getenv("ANDROID_HOME")?.let(::File)?.isDirectory == true)
    }

    @Test
    fun androidLibraryUnitTestsRunMutation() {
        val project = KgeneProject().androidLibraryProject()
        build(project.rootDir, ":lib:kgeneRun", "-Pkgene")

        val lib = project.rootDir.resolve("lib")
        assertContains(lib.kgeneReport().readText(), MUTANTS_PRESENT)
        assertTrue(lib.reportedCounts().getValue("KILLED") > 0)
        assertContains(project.rootDir.combinedReport().readText(), "{\"path\":\":lib\",\"target\":null,\"status\":\"COMPLETED\"")
    }

    @Test
    fun androidLibraryWithoutFlagIsNotMutated() {
        val project = KgeneProject().androidLibraryProject()
        val result = build(project.rootDir, ":lib:testDebugUnitTest", "tasks", "--all")

        assertFalse("kgeneRun" in result.output)
        assertFalse(project.rootDir.resolve("lib/build/kgene").exists())
    }

    @Test
    fun androidVariantPicksAFlavor() {
        val flavors = "android { flavorDimensions += \"tier\"\n productFlavors { create(\"demo\") { dimension = \"tier\" } } }\n"
        val project = KgeneProject().androidLibraryProject(flavors + "kgene { androidVariant.set(\"demoDebug\") }\n")
        build(project.rootDir, ":lib:kgeneRun", "-Pkgene")

        assertTrue(project.rootDir.resolve("lib").reportedCounts().getValue("KILLED") > 0)
    }

    @Test
    fun androidCustomSourcesProvideReplacementFunctions() {
        val replacement = devKitSource("fun plusOne(value: Int): Int = value + 1", packageName = "test.kgene", sourceSet = "kgene")
        val project = KgeneProject().androidLibraryProject(librarySources = listOf(replacement))
        project.rootDir.resolve("lib/kgene-mutants.json").writeText(PLUS_ONE_RULE)
        build(project.rootDir, ":lib:kgeneRun", "-Pkgene")

        assertTrue("CUSTOM" in project.rootDir.resolve("lib").reportedOperators())
    }
}
