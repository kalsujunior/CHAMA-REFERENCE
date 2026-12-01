package com.kalsu.relive.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SnapshotReadTest {
    @Test
    fun missingSnapshotIsDifferentFromCorruption() {
        assertTrue(readSnapshot<String>(null) { it } is SnapshotRead.Empty)
    }

    @Test
    fun validSnapshotReturnsDecodedValue() {
        val result = readSnapshot("saved") { it.uppercase() }
        assertEquals(SnapshotRead.Valid("SAVED"), result)
    }

    @Test
    fun corruptSnapshotRetainsOriginalPayload() {
        val raw = """{"unfinished":"""
        val result = readSnapshot(raw) { throw IllegalArgumentException("invalid snapshot") }
        assertEquals(SnapshotRead.Corrupt(raw), result)
    }

    @Test
    fun decoderFailureCannotBecomeAnEmptySnapshot() {
        val result = readSnapshot("not-an-array") { throw IllegalStateException("decode failed") }
        assertTrue(result is SnapshotRead.Corrupt)
    }
}
