package com.infinum.kgene.runner.fixture

import com.infinum.kgene.runtime.kgeneCheck

object Crasher {
    fun allocate(size: Int): Int {
        if (kgeneCheck(1)) throw OutOfMemoryError("Java heap space")
        if (kgeneCheck(2)) throw StackOverflowError()
        return size
    }
}
