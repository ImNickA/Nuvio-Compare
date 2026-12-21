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

    fun take(url: String?): List<StreamItem> {
        val links = pending
        pending = emptyList()
        if (created.elapsedNow().inWholeSeconds > 60 || url == null || links.firstOrNull()?.url != url) {
            return emptyList()
        }
        return links
    }
}
