package com.namazcounter.domain

/**
 * One scheduled prayer entry inside a continuous multi-Namaz queue.
 * [uid] uniquely identifies duplicate entries (e.g., two 2-rakat Sunnah sets in the same queue).
 */
data class QueuedPrayerItem(
    val uid: Long,
    val prayer: Prayer,
)

/**
 * Immutable pure-Kotlin state for queuing multiple Namaz back-to-back (e.g., Sunnah 4 -> Dhuhr 4 -> Sunnah 2,
 * or Isha 4 -> Sunnah 2 -> Witr 3) and stepping through them continuously in a single session.
 */
data class PrayerQueueState(
    val items: List<QueuedPrayerItem> = emptyList(),
    val currentIndex: Int = 0,
    val nextUid: Long = 1L,
) {
    val isEmpty: Boolean get() = items.isEmpty()
    val size: Int get() = items.size
    val totalRakats: Int get() = items.sumOf { it.prayer.rakats }
    val currentOrNull: QueuedPrayerItem? get() = items.getOrNull(currentIndex)
    val nextOrNull: QueuedPrayerItem? get() = items.getOrNull(currentIndex + 1)
    val hasNext: Boolean get() = currentIndex + 1 < items.size
    val remainingCount: Int get() = (items.size - currentIndex).coerceAtLeast(0)

    fun enqueue(prayer: Prayer): PrayerQueueState {
        if (items.size >= MAX_QUEUE_SIZE) return this
        return copy(
            items = items + QueuedPrayerItem(uid = nextUid, prayer = prayer),
            nextUid = nextUid + 1L,
        )
    }

    fun enqueueAll(prayers: List<Prayer>): PrayerQueueState {
        var state = this
        for (p in prayers) {
            state = state.enqueue(p)
        }
        return state
    }

    fun replaceWith(prayers: List<Prayer>): PrayerQueueState =
        PrayerQueueState(nextUid = nextUid).enqueueAll(prayers)

    fun removeAt(index: Int): PrayerQueueState {
        if (index !in items.indices) return this
        val updated = items.filterIndexed { i, _ -> i != index }
        val nextIdx = when {
            updated.isEmpty() -> 0
            index < currentIndex -> (currentIndex - 1).coerceAtLeast(0)
            else -> currentIndex.coerceAtMost(updated.lastIndex)
        }
        return copy(items = updated, currentIndex = nextIdx)
    }

    fun moveUp(index: Int): PrayerQueueState {
        if (index <= 0 || index !in items.indices) return this
        val mutable = items.toMutableList()
        val tmp = mutable[index - 1]
        mutable[index - 1] = mutable[index]
        mutable[index] = tmp
        return copy(items = mutable)
    }

    fun moveDown(index: Int): PrayerQueueState {
        if (index < 0 || index >= items.lastIndex) return this
        val mutable = items.toMutableList()
        val tmp = mutable[index + 1]
        mutable[index + 1] = mutable[index]
        mutable[index] = tmp
        return copy(items = mutable)
    }

    fun advance(): PrayerQueueState {
        if (!hasNext) return this
        return copy(currentIndex = currentIndex + 1)
    }

    fun clear(): PrayerQueueState = PrayerQueueState(nextUid = nextUid)

    fun toPrayerList(): List<Prayer> = items.map { it.prayer }

    companion object {
        const val MAX_QUEUE_SIZE: Int = 12
    }
}
