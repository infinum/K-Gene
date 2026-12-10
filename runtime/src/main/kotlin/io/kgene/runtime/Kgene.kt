package io.kgene.runtime

import java.util.BitSet

object KgeneState {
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

fun kgeneCheck(id: Int): Boolean {
    if (KgeneState.active == id) return true
    if (KgeneState.recording) KgeneState.hit(id)
    return false
}
