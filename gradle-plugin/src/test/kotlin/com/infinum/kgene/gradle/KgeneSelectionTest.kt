package com.infinum.kgene.gradle

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import org.gradle.api.GradleException

class KgeneSelectionTest {
    @Test
    fun missingPropertySelectsNothing() {
        assertEquals(KgeneSelection.None, selectedModules(null))
    }

    @Test
    fun bareFlagSelectsEveryModule() {
        assertEquals(KgeneSelection.All, selectedModules(""))
    }

    @Test
    fun listSelectsThoseModules() {
        assertEquals(KgeneSelection.Modules(setOf(":a", ":b")), selectedModules(":a, :b"))
    }

    @Test
    fun namesWithoutLeadingColonAreProjectPaths() {
        assertEquals(KgeneSelection.Modules(setOf(":a", ":b:c")), selectedModules("a,b:c"))
    }

    @Test
    fun selectionMatchesProjectPaths() {
        val selection = selectedModules(":a")
        assertEquals(listOf(true, false), listOf(selection.includes(":a"), selection.includes(":b")))
        assertEquals(true, KgeneSelection.All.includes(":b"))
        assertEquals(false, KgeneSelection.None.includes(":a"))
    }

    @Test
    fun eachModuleGetsItsOwnIdRangeBySortedPath() {
        val selected = listOf(":data", ":app", ":domain")

        assertEquals(listOf(0, 1 shl 20, 2 shl 20), listOf(":app", ":data", ":domain").map { mutantIdOffset(selected, it) })
    }

    @Test
    fun tooManyModulesFail() {
        val selected = (0..2048).map { ":m%04d".format(it) }

        assertEquals(2047 shl 20, mutantIdOffset(selected, ":m2047"))
        val error = assertFailsWith<GradleException> { mutantIdOffset(selected, ":m2048") }
        assertContains(error.message.orEmpty(), "2048")
    }
}
