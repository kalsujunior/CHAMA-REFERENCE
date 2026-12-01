package com.kalsu.relive.data

/**
 * Distinguishes a genuinely empty snapshot from unreadable persisted data.
 * The raw payload is retained so callers can preserve it before any write.
 */
internal sealed interface SnapshotRead<out T> {
    data object Empty : SnapshotRead<Nothing>
    data class Valid<T>(val value: T) : SnapshotRead<T>
    data class Corrupt(val raw: String) : SnapshotRead<Nothing>
}

internal fun <T> readSnapshot(raw: String?, decode: (String) -> T): SnapshotRead<T> {
    if (raw == null) return SnapshotRead.Empty
    return try {
        SnapshotRead.Valid(decode(raw))
    } catch (_: Exception) {
        SnapshotRead.Corrupt(raw)
    }
}
