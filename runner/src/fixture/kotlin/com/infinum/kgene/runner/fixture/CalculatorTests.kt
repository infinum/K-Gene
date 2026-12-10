package com.infinum.kgene.runner.fixture

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.fail
import org.junit.jupiter.api.Test

class CalculatorTests {
    @Test
    fun killsTheMutant() {
        assertEquals(5, Calculator.add(2, 3))
    }

    @Test
    fun ignoresTheMutant() {
        Calculator.add(2, 3)
    }

    @Test
    fun alwaysFails() {
        Calculator.add(1, 1)
        fail<Unit>("always fails")
    }
}
