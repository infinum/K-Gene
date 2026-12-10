package com.infinum.kgene.runner.fixture

import com.infinum.kgene.runtime.kgeneCheck

object Calculator {
    fun add(a: Int, b: Int): Int = if (kgeneCheck(0)) a - b else a + b
}
