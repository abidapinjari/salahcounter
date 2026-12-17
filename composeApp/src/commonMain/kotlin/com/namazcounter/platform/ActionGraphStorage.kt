package com.namazcounter.platform

import com.namazcounter.domain.fusion.trace.FusionTraceSnapshot

/**
 * Offline app-private persistence (last 5 session traces) and system share-sheet export
 * (`.action-graph.html` + `.trace.csv`) for Detection V3 Action Graphs.
 */
expect object ActionGraphStorage {
    fun saveTrace(sessionId: String, snapshot: FusionTraceSnapshot): Boolean
    fun loadTrace(sessionId: String): FusionTraceSnapshot?
    fun hasTrace(sessionId: String): Boolean
    fun deleteTrace(sessionId: String)
    fun clearAllTraces()
    fun shareActionGraph(snapshot: FusionTraceSnapshot, baseName: String): Boolean
}

internal const val MAX_SAVED_ACTION_TRACES = 5

internal fun sanitizeTraceId(raw: String): String {
    val cleaned = raw.replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
    return if (cleaned.isEmpty()) "session" else cleaned
}

/** Pure helper returning IDs that should be pruned to retain at most [maxKeep] newest entries. */
internal fun selectTraceIdsToPrune(
    idsOrderedNewestFirst: List<String>,
    maxKeep: Int = MAX_SAVED_ACTION_TRACES,
): List<String> {
    if (idsOrderedNewestFirst.size <= maxKeep) return emptyList()
    return idsOrderedNewestFirst.drop(maxKeep.coerceAtLeast(0))
}
