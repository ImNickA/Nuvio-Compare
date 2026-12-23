package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUUID

@Composable
internal actual fun StreamTestButton(result: SmartStreamsResult, onPlay: (StreamItem) -> Unit) {
    androidx.compose.runtime.SideEffect { installStreamChecks() }
    val candidates = remember(result) {
        val streams = result.sortedStreams ?: result.listState.filteredGroups.flatMap { it.streams }
        val eligible = streams.filter {
            it.url?.startsWith("https://", ignoreCase = true) == true &&
                it.infoHash == null && it.clientResolve == null && it.serverTarget == null &&
                it.behaviorHints.clearKeys == null && it.behaviorHints.proxyHeaders?.request.isNullOrEmpty()
        }.distinctBy { it.url }
        // Sample one per provider before filling open slots in Smart Streams order.
        (eligible.distinctBy { it.addonId } + eligible).distinctBy { it.url }.take(8)
    }
    if (candidates.isEmpty()) return
    val event = remember { NSUUID().UUIDString }
    val selected = remember { mutableListOf<StreamItem>() }
    val play = rememberUpdatedState(onPlay)
    val center = NSNotificationCenter.defaultCenter
    DisposableEffect(event) {
        val observer = center.addObserverForName(event, null, null) { note ->
            val links = (note?.`object` as? String).orEmpty().split(",")
                .mapNotNull { it.toIntOrNull()?.let(selected::getOrNull) }
                .distinctBy { it.url }
            selected.clear()
            ComparedLinks.prepare(links)
            links.firstOrNull()?.let { play.value(it) }
        }
        onDispose { center.removeObserver(observer) }
    }
    SecondaryButton("Test streams · AirPlay", {
        selected.clear()
        selected.addAll(candidates)
        val rows = candidates.map { stream ->
            listOf(stream.url.orEmpty(), stream.addonName,
                (stream.name ?: stream.title).orEmpty().take(80))
        }
        center.postNotificationName("NuvioCompareSources", rows, mapOf<Any?, Any?>("event" to event))
    }, Modifier.fillMaxWidth())
}

private suspend fun verifyBackup(url: String): String {
    val center = NSNotificationCenter.defaultCenter
    val event = NSUUID().UUIDString
    val answer = kotlinx.coroutines.CompletableDeferred<String>()
    val observer = center.addObserverForName(event, null, null) { note ->
        answer.complete((note?.`object` as? String) ?: "Check failed")
    }
    return try {
        center.postNotificationName("NuvioVerifyBackup", url, mapOf<Any?, Any?>("event" to event))
        answer.await()
    } finally {
        center.removeObserver(observer)
        if (!answer.isCompleted) center.postNotificationName("NuvioCancelBackup", event)
    }
}

internal actual fun installStreamChecks() {
        ComparedLinks.verify = ::verifyBackup
        val defaults = platform.Foundation.NSUserDefaults.standardUserDefaults
        fun key(id: String) = "compare.reliability." + id.hashCode()
        ComparedLinks.rank = { id ->
            val raw = defaults.doubleForKey(key(id))
            if (raw == 0.0) 0.5 else raw
        }
        ComparedLinks.record = { id, success ->
            if (id.isNotBlank()) defaults.setDouble(
                (ComparedLinks.rank(id) * 0.8 + if (success) 0.2 else 0.0).coerceIn(0.01, 0.99),
                forKey = key(id))
        }
    }
