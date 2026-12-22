package com.nuvio.app.features.livetv

internal const val moviPlaylist="https://movitv.pro/f1.txt"
internal class MoviItem(val name:String,val direct:String?,val handoff:String?)
internal fun readMovi(text:String):List<MoviItem> {
    require(text.length<=1000000)
    val items=mutableListOf<MoviItem>()
    var label:String?=null
    for(line in text.lineSequence().map { it.trim() }) {
        if(line.startsWith("#EXTINF:")) {
            label=line.substringAfterLast(',').trim().take(80)
            continue
        }
        if(label==null || line.isEmpty() || line.startsWith('#')) continue
        val name=label.ifBlank { "F1 source ${items.size+1}" }
        label=null
        if(line.length>4096 || line.any { it.code !in 33..126 }) continue
        if(line.startsWith("https://") && !line.contains('|') && '@' !in line.substringAfter("://").substringBefore('/')) {
            items+=MoviItem(name,line,null)
        } else if(line.contains('|') && "://" !in line) {
            // Keep each opaque entry intact as one URL path component. Only the original player can interpret it.
            val escaped=buildString {
                for(c in line) if(c.isLetterOrDigit() || c in "-._~") append(c)
                else append("%"+c.code.toString(16).uppercase().padStart(2,'0'))
            }
            items+=MoviItem(name,null,"strymtv://player/$escaped")
        }
        if(items.size==100) break
    }
    return items
}
