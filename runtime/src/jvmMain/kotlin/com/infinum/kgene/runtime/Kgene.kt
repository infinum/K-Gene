package com.infinum.kgene.runtime

import java.util.BitSet

public object KgeneState {
    @JvmField
    @Volatile
    public var active: Int = -1

    @JvmField
    @Volatile
    public var recording: Boolean = false

    private val hits = BitSet()

    public fun hit(id: Int): Unit = synchronized(hits) { hits.set(id) }

    public fun drainHits(): IntArray = synchronized(hits) {
        val result = hits.stream().toArray()
        hits.clear()
        result
    }
}

public fun kgeneCheck(id: Int): Boolean {
    if (KgeneState.active == id) return true
    if (KgeneState.recording) KgeneState.hit(id)
    return false
}
