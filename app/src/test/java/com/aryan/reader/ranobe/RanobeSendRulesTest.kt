package com.aryan.reader.ranobe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RanobeSendRulesTest {
    @Test fun noteIsTrimmedAndLimited() {
        assertNull(clampNote("   "))
        assertEquals("sase", clampNote(" sase "))
        assertEquals(RANOBE_NOTE_LIMIT, clampNote("a".repeat(5000))!!.length)
    }

    @Test fun untouchedVolumeIsNotSent() {
        assertFalse(shouldSendVolume(read = false, hasScore = false, hasNote = false, sentBefore = false))
        assertTrue(shouldSendVolume(read = false, hasScore = false, hasNote = true, sentBefore = false))
        assertTrue(shouldSendVolume(read = false, hasScore = false, hasNote = false, sentBefore = true))
    }

    @Test fun specialVolumesDoNotCount() {
        val reading = seriesReading(listOf(VolumeFlags(read = true, special = false), VolumeFlags(read = false, special = true)), 1)
        assertTrue(reading.complete)
        assertEquals(1, reading.volumesRead)
        assertFalse(seriesReading(listOf(VolumeFlags(true, false)), 2).complete)
        assertFalse(seriesReading(emptyList(), 0).complete)
    }

    @Test fun onlyOldSentEntriesAreDropped() {
        val entries = listOf(
            Triple("a", SendState.SENT, 1L), Triple("b", SendState.SENT, 2L),
            Triple("c", SendState.FAILED, 0L), Triple("d", SendState.WAITING, 0L),
        )
        assertEquals(listOf("a"), sentKeysToDrop(entries, keep = 1))
    }
}
