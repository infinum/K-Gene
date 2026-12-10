package com.infinum.kgene.runtime

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KgeneTest {

    @AfterTest
    fun reset() {
        KgeneState.active = -1
        KgeneState.recording = false
        KgeneState.drainHits()
    }

    @Test
    fun activeIdReturnsTrue() {
        KgeneState.active = 7

        assertTrue(kgeneCheck(7))
        assertFalse(kgeneCheck(8))
    }

    @Test
    fun recordingCollectsHitsOnce() {
        KgeneState.recording = true

        kgeneCheck(3)
        kgeneCheck(3)
        kgeneCheck(1)

        assertContentEquals(intArrayOf(1, 3), KgeneState.drainHits())
        assertContentEquals(intArrayOf(), KgeneState.drainHits())
    }

    @Test
    fun notRecordingCollectsNothing() {
        kgeneCheck(3)

        assertContentEquals(intArrayOf(), KgeneState.drainHits())
    }
}
