package com.infinum.kgene.compiler

import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith

class MutantIdRangeTest {
    @Test
    fun aFullRangeIsAccepted() {
        checkMutantCount(1 shl 20, ":core")
    }

    @Test
    fun moreMutantsThanTheRangeFailWithTheModuleName() {
        val error = assertFailsWith<IllegalStateException> { checkMutantCount((1 shl 20) + 1, ":core") }

        assertContains(error.message.orEmpty(), "':core'")
        assertContains(error.message.orEmpty(), "1048577 mutants")
        assertContains(error.message.orEmpty(), "1,048,576")
    }
}
