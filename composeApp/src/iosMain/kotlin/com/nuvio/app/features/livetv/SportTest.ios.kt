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

internal actual fun openRaceRoom(round:Int,session:String,slug:String) {
    NSNotificationCenter.defaultCenter.postNotificationName("NuvioRaceRoom","$round|$session|$slug")
}

internal actual fun observeReplay(play:(String,String,String)->Unit):()->Unit {
    val center = NSNotificationCenter.defaultCenter
    val token = center.addObserverForName("NuvioPlayReplay",null,platform.Foundation.NSOperationQueue.mainQueue) { note ->
        val url=note?.`object` as? String
        val slug=note?.userInfo?.get("slug") as? String
        val title=note?.userInfo?.get("title") as? String
        if(url!=null && slug!=null && title!=null && url.startsWith("https://")) play(slug,title,url)
    }
    return { center.removeObserver(token) }
}

internal actual fun watchSplits(start:Long,session:String,update:(String)->Unit):()->Unit {
    val center=NSNotificationCenter.defaultCenter
    val id=NSUUID().UUIDString
    val observer=center.addObserverForName(id,null,null) { note ->
        update(note?.`object` as? String ?: "")
    }
    center.postNotificationName("NuvioTimingCommand","$id|$start|$session")
    return {
        center.removeObserver(observer)
        center.postNotificationName("NuvioTimingCommand",id)
    }
}
