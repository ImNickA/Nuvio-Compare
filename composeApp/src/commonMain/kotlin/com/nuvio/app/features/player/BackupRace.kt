package com.nuvio.app.features.player

import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

internal data class BackupResult(val winner: String?, val failures: Map<String, String>)

// Keep the queue on the caller. A cancelled probe can still win on a later attempt.
internal suspend fun raceBackups(
    candidates: List<String>,
    verified: Set<String>,
    check: suspend (String) -> String,
): BackupResult = coroutineScope {
    val ordered = candidates.sortedByDescending { it in verified }
    val pending = ordered.iterator()
    val results = Channel<Pair<String, String>>(Channel.UNLIMITED)
    val failures = mutableMapOf<String, String>()
    val workers = mutableListOf<kotlinx.coroutines.Job>()
    fun startNext() {
        if (!pending.hasNext()) return
        val url = pending.next()
        workers += launch {
            val status = try {
                withTimeoutOrNull(32000L) { check(url) } ?: "Timed out"
            } catch (e: Exception) {
                kotlinx.coroutines.currentCoroutineContext().ensureActive()
                "Check failed"
            }
            results.send(url to status)
        }
    }
    repeat(3) { startNext() }
    try {
        repeat(candidates.size) {
            val (url, status) = results.receive()
            if (status == "yes") return@coroutineScope BackupResult(url, failures)
            failures[url] = status
            startNext()
        }
        BackupResult(null, failures)
    } finally {
        workers.forEach { it.cancel() }
    }
}
