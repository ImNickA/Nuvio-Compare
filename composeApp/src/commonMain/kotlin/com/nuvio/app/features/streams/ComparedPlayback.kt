package com.nuvio.app.features.streams

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.features.player.raceBackups
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal expect fun installStreamChecks()

internal suspend fun rankedForCompare(
    streams: List<StreamItem>, debridEnabled: Boolean, episode: Boolean,
): List<StreamItem> {
    val device = currentSmartDeviceProfile()
    val settings = SmartStreamSettingsRepository.state.value
    return withContext(SmartStreamRanking.dispatcher) {
        SmartStreamRanking.rankForAutoPlay(streams, settings, device, debridEnabled, episode)
            .ranked.map { it.stream }
    }
}

private fun StreamItem.canSample(): Boolean =
    url?.startsWith("https://", ignoreCase = true) == true && infoHash == null &&
        serverTarget == null && clientResolve == null && behaviorHints.clearKeys == null &&
        behaviorHints.proxyHeaders?.request.isNullOrEmpty() &&
        behaviorHints.proxyHeaders?.response.isNullOrEmpty()

// Called on the main thread, including autoplay before a stream screen is composed.
internal suspend fun chooseComparedStream(ranked: List<StreamItem>): StreamItem? {
    val first = ranked.firstOrNull { !it.shouldOpenExternally } ?: return null
    installStreamChecks()
    // Local files and provider-managed streams need their own playback preparation.
    if (first.url?.startsWith("file:", ignoreCase = true) == true) return first
    val direct = ranked.filter { it.canSample() }.distinctBy { it.url }
    if (direct.isEmpty()) return first
    val ordered = (direct.distinctBy { it.addonId } + direct).distinctBy { it.url }.take(12)
    val race = withTimeoutOrNull(32_000L) {
        raceBackups(ordered.mapNotNull { it.url }, emptySet(), ComparedLinks.verify)
    } ?: return null
    val winner = race.winner ?: return null
    val selected = ordered.first { it.url == winner }
    ComparedLinks.queueWinner(selected, ordered.filter { it.url != winner && it.url !in race.failures })
    return selected
}

@Composable
internal fun ComparedBestButton(
    state: StreamsUiState, debridEnabled: Boolean, episode: Boolean,
    onPlay: (StreamItem) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val play by rememberUpdatedState(onPlay)
    val streams = state.allStreams
    var job by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(state.requestToken, state.selectedFilter, episode) {
        onDispose { job?.cancel(); job = null }
    }
    if (streams.isEmpty()) return
    SecondaryButton(
        if (job != null) "Checking English streams…  ·  Cancel" else "▶  Play best for this device",
        {
            val running = job
            if (running != null) {
                running.cancel()
                job = null
            } else {
                val next = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
                    try {
                        val ranked = rankedForCompare(streams, debridEnabled, episode)
                        val winner = chooseComparedStream(ranked)
                        if (winner != null) play(winner)
                        else NuvioToastController.show("No verified match. Try another filter or choose a source.")
                    } finally {
                        if (job === coroutineContext[Job]) job = null
                    }
                }
                job = next
                next.start()
            }
        },
        Modifier.fillMaxWidth(),
    )
}
