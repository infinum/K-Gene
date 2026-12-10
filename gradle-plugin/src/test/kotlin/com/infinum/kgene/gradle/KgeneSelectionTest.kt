package com.infinum.kgene.gradle

import kotlin.test.Test
import kotlin.test.assertEquals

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
}
