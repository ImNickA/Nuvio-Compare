package com.nuvio.app.features.player

import kotlinx.coroutines.CompletableDeferred
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUUID

internal actual suspend fun presentAirPlay(url: String, positionMs: Long): Long? {
    val center = NSNotificationCenter.defaultCenter
    val event = NSUUID().UUIDString
    val result = CompletableDeferred<Long?>()
    val observer = center.addObserverForName(event, null, null) { note ->
        result.complete((note?.`object` as? String)?.toLongOrNull()?.takeIf { it >= 0 })
    }
    return try {
        center.postNotificationName("NuvioViewerAirPlay", url,
            mapOf<Any?, Any?>("event" to event, "start" to positionMs.toString()))
        result.await()
    } finally {
        center.removeObserver(observer)
        if (!result.isCompleted) center.postNotificationName("NuvioDismissAirPlay", event)
    }
}
