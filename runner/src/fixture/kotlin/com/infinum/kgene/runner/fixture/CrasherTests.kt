package com.infinum.kgene.runner.fixture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CrasherTests {
    @Test
    fun allocatesTheRequestedSize() {
        assertEquals(3, Crasher.allocate(3))
    }
}
