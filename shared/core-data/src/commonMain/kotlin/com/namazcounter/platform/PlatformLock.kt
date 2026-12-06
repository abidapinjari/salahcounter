package com.namazcounter.platform

/**
 * Lightweight re-entrant cross-platform mutual-exclusion lock used by shared repositories
 * (`PrayerHistoryRepository`, `SessionAuditRepository`, `SessionSequenceDeduplicator`) so
 * background Wear Data Layer binder / I/O threads and the Compose UI main thread never race.
 */
expect class PlatformLock() {
    fun <T> withLock(block: () -> T): T
}
