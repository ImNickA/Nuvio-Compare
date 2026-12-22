package com.nuvio.app.features.livetv

import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSUUID

internal actual suspend fun testSport(url:String):Boolean {
    val center = NSNotificationCenter.defaultCenter
    val event = NSUUID().UUIDString
    val answer = kotlinx.coroutines.CompletableDeferred<Boolean>()
    val observer = center.addObserverForName(event, null, null) { note ->
        answer.complete(note?.`object` == "yes")
    }
    return try {
        center.postNotificationName("NuvioVerifyBackup",url,mapOf<Any?,Any?>("event" to event,"sport" to "true"))
        answer.await()
    } finally {
        center.removeObserver(observer)
        if(!answer.isCompleted) center.postNotificationName("NuvioCancelBackup",event)
    }
}
