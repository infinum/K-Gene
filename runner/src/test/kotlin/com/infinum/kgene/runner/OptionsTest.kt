package com.infinum.kgene.runner

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class OptionsTest {
    @Test
    fun missingManifestIsAnError() {
        val error = assertFailsWith<IllegalStateException> {
            parseOptions(arrayOf("--report-dir", "r", "--project-dir", "p"))
        }

        assertEquals("missing --manifest", error.message)
    }

    @Test
    fun parsesRepeatedTestRootsAndFlags() {
        val options = parseOptions(
            arrayOf("--manifest", "m", "--report-dir", "r", "--project-dir", ".", "--full-matrix", "--timeout-floor", "500", "--operators", "A.*"),
        )

        assertEquals(true, options.fullMatrix)
        assertEquals(500, options.timeoutFloorMillis)
        assertEquals("A.*", options.operators?.pattern)
    }
}
