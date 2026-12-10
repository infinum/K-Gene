package com.infinum.kgene.gradle

import com.autonomousapps.kit.GradleBuilder.build
import com.autonomousapps.kit.GradleBuilder.buildAndFail
import kotlin.test.assertContains
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jetbrains.kotlin.compiler.plugin.devkit.test.assertOutputContains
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
    }

    @Test
    fun moduleListSkipsOtherModules() {
        val project = KgeneProject().moduleProject(":a", ":b")
        val result = build(project.rootDir, "tasks", "--all", "-Pkgene=:a")

        assertTrue("a:kgeneRun" in result.output)
        assertFalse("b:kgeneRun" in result.output)
    }

    @Test
    fun configurationCacheReused() {
        val project = KgeneProject(readOnlyConfigurationCache = false).gradleProject
        build(project.rootDir, "kgeneRun", "-Pkgene", "--configuration-cache")
        val second = build(project.rootDir, "kgeneRun", "-Pkgene", "--configuration-cache")

        second.assertOutputContains("Reusing configuration cache")
    }

    @Test
    fun kotlin21Fails() {
        val project = KgeneProject(kotlinVersion = "2.1.21").gradleProject
        val result = buildAndFail(project.rootDir, "build")

        result.assertOutputContains("2.2.0")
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
