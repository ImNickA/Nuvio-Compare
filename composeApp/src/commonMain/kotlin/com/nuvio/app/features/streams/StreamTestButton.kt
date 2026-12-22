package com.nuvio.app.features.streams

import androidx.compose.runtime.Composable

@Composable
internal expect fun StreamTestButton(result: SmartStreamsResult, onPlay: (StreamItem) -> Unit)

// Hand a single comparison's verified alternatives to its player on the main thread.
internal object ComparedLinks {
    private var pending = emptyList<StreamItem>()
    private var created = kotlin.time.TimeSource.Monotonic.markNow()

    fun prepare(links: List<StreamItem>) {
        pending = links
        created = kotlin.time.TimeSource.Monotonic.markNow()
    }

    var rank: (String) -> Double = { 0.5 }
    var record: (String, Boolean) -> Unit = { _, _ -> }
    var verify: suspend (String) -> String = { "Check unavailable" }
    private var tested = emptySet<String>()

    fun includeAlternatives(selected: StreamItem, streams: List<StreamItem>) {
        val verified = take(selected.url)
        tested = verified.mapNotNull { it.url }.toSet()
        val eligible = streams.filter {
            it.url?.startsWith("https://") == true && it.infoHash == null &&
                it.serverTarget == null && it.clientResolve == null && it.behaviorHints.clearKeys == null &&
                it.behaviorHints.proxyHeaders?.request.isNullOrEmpty() && it.url != selected.url
        }
        val ranked = eligible.sortedByDescending { rank(it.addonId) }
        val diverse = ranked.distinctBy { it.addonId }.sortedBy { it.addonId == selected.addonId }
        prepare((listOf(selected) + verified + diverse + ranked).distinctBy { it.url }.take(12))
    }

    fun verifiedUrls(): Set<String> = tested

    fun take(url: String?): List<StreamItem> {
        val links = pending
        pending = emptyList()
        if (created.elapsedNow().inWholeSeconds > 60 || url == null || links.firstOrNull()?.url != url) {
            return emptyList()
        }
        return links
    }
}
