package com.nuvio.app.features.livetv

internal actual suspend fun testSport(url:String):Boolean = false

internal actual fun openRaceRoom(round:Int,session:String,slug:String) {
}

internal actual fun observeReplay(play:(String,String,String)->Unit):()->Unit = {}

internal actual fun watchSplits(start:Long,session:String,update:(String)->Unit):()->Unit = {}
