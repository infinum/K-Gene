package io.kmut.runtime

import java.util.BitSet

object KmutState {
    @JvmField
    @Volatile
    var active: Int = -1

    @JvmField
    @Volatile
    var recording: Boolean = false

    private val hits = BitSet()

    fun hit(id: Int) = synchronized(hits) { hits.set(id) }

    fun drainHits(): IntArray = synchronized(hits) {
        val result = hits.stream().toArray()
        hits.clear()
        result
    }
}

fun kmutCheck(id: Int): Boolean {
    if (KmutState.active == id) return true
    if (KmutState.recording) KmutState.hit(id)
    return false
}
