package com.infinum.kgene.runner

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals

class ManifestTest {
    private val projectDir = createTempDirectory("kgene-manifest").toFile()

    private fun manifestFile(): File = File(projectDir, "manifest.tsv").apply {
        writeText(
            listOf(
                "#pluginMillis=42",
                "#rule=noop\tdrops the call\tremoveCall\t7",
                "#skipped=${projectDir}/src/A.kt\t5\tdemo.A.k\tcopies too large",
                "0\t${projectDir}/src/A.kt\t3\tdemo.A.f\tArithmetic\t+ to -\thash0\ta + b\t",
                "1\t${projectDir}/src/A.kt\t4\tdemo.A.g\tBoolean\ttrue to false\thash1\tx == y\tnote text",
                "2\t${projectDir}/src/B.kt\t9\tdemo.B.h\tArithmetic\t* to /\thash2\ta * b\t",
            ).joinToString("\n") + "\n",
        )
    }

    @Test
    fun readsMutantsRulesAndPluginMillis() {
        val manifest = Manifest.read(manifestFile(), projectDir, operators = null)

        assertEquals(3, manifest.mutants.size)
        assertEquals(1, manifest.rules.size)
        assertEquals(RuleInfo("noop", "drops the call", "removeCall", 7).sites, manifest.rules.single().sites)
        assertEquals(42, manifest.pluginMillis)
        assertEquals("src/A.kt", manifest.mutants[0].file)
        assertEquals("note text", manifest.mutants[1].note)
    }

    @Test
    fun operatorRegexFiltersRows() {
        val manifest = Manifest.read(manifestFile(), projectDir, operators = Regex("Arithmetic"))

        assertEquals(listOf(0, 2), manifest.mutants.map { it.id })
    }

    @Test
    fun missingManifestMeansNoMutants() {
        val manifest = Manifest.read(File(projectDir, "absent.tsv"), projectDir, operators = null)

        assertEquals(emptyList(), manifest.mutants)
        assertEquals(emptyList(), manifest.rules)
        assertEquals(0, manifest.pluginMillis)
    }
}
