package com.nuvio.app.features.livetv

import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.coroutines.*
import kotlinx.serialization.json.*
import kotlin.time.Instant
import kotlin.math.abs

// Per-session, separate from the static season. Never index a different year's data by round alone.
internal class ClassificationFeed(
    val results:List<F1Result> = emptyList(),
    val quali:List<F1Quali> = emptyList(),
    val sprint:List<F1Sprint> = emptyList(),
    val order:Map<String,List<Int>> = emptyMap(),
    val tyres:Map<String,List<F1Stint>> = emptyMap()
)
private fun JsonObject.field(key:String)=(this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.number(key:String)=field(key).toIntOrNull() ?: 0
private fun JsonObject.objOrEmpty(key:String)=this[key] as? JsonObject ?: JsonObject(emptyMap())
private fun JsonObject.millis(key:String)=runCatching { Instant.parse(field(key)).toEpochMilliseconds() }.getOrNull()
private fun JsonObject.code()=objOrEmpty("Driver").field("code")
private fun JsonObject.teamId()=objOrEmpty("Constructor").field("constructorId")
private fun JsonObject.gap()=objOrEmpty("Time").field("time").ifBlank { field("status") }

internal suspend fun classification(gp:GP,kind:String,fetch:suspend (String)->String={ fetchAddonResponseText(it,true) }):ClassificationFeed {
    suspend fun get(url:String)=withTimeout(14000L) { Json.parseToJsonElement(fetch(url)) }
    val (path,field)=when(kind) {
        "Sprint" -> "sprint" to "SprintResults"
        "Qualifying" -> "qualifying" to "QualifyingResults"
        else -> "results" to "Results"
    }
    val table=get("https://api.jolpi.ca/ergast/f1/${gp.season}/${gp.round}/$path/").jsonObject["MRData"]!!.jsonObject["RaceTable"]!!.jsonObject
    val race=table["Races"]!!.jsonArray.single().jsonObject
    require(race.number("season")==gp.season && race.number("round")==gp.round)
    val date=Instant.parse(race.field("date")+"T00:00:00Z").toEpochMilliseconds()
    require(gp.start-date in -86400000L..172799999L)
    val rows=race[field]!!.jsonArray.map { it.jsonObject }.sortedBy { it.number("position") }
    require(rows.isNotEmpty() && rows.all { it.code().isNotBlank() && it.number("position")>0 } && rows.distinctBy { it.code() }.size==rows.size)
    if(kind=="Qualifying") return ClassificationFeed(quali=rows.map { row ->
        F1Quali(row.code(),row.teamId(),row.number("position"),(1..3).map { row.field("Q$it").takeIf(String::isNotBlank) })
    })
    if(kind=="Sprint") return ClassificationFeed(sprint=rows.map {
        F1Sprint(it.code(),it.teamId(),it.number("position"),it.field("grid"),it.gap(),it.field("points"))
    })
    val results=rows.map {
        F1Result(it.code(),it.teamId(),it.number("position"),it.number("grid"),it.gap(),it.field("points"),it.number("laps"),
            it.objOrEmpty("FastestLap").objOrEmpty("Time").field("time").ifBlank { "—" })
    }
    val codes=rows.associate { it.number("number") to it.code() }
    suspend fun optional(endpoint:String):List<JsonObject> = try {
        get("https://api.openf1.org/v1/$endpoint").jsonArray.map { it.jsonObject }
    } catch(e:Exception) { currentCoroutineContext().ensureActive(); emptyList() }
    val session=optional("sessions?year=${gp.season}&session_name=Race").singleOrNull {
        it.field("session_name")=="Race" && abs((it.millis("date_start") ?: 0L)-gp.start)<43200000L
    }?.number("session_key") ?: return ClassificationFeed(results)
    val stints=optional("stints?session_key=$session").filter { it.number("lap_start")>0 && it.number("lap_end")>=it.number("lap_start") }
        .groupBy { it.number("driver_number") }
    val tyres=codes.mapNotNull { (num,code) ->
        val list=stints[num] ?: return@mapNotNull null
        code to list.sortedBy { it.number("lap_start") }.map { F1Stint(it.number("lap_start"),it.number("lap_end"),it.field("compound").take(1)) }
    }.toMap()
    val laps=optional("laps?session_key=$session").groupBy { it.number("driver_number") }
    val changes=optional("position?session_key=$session").groupBy { it.number("driver_number") }
    val order=codes.mapNotNull { (num,code) ->
        val times=changes[num]?.mapNotNull { p -> p.millis("date")?.let { it to p.number("position") } }?.sortedBy { it.first } ?: return@mapNotNull null
        val points=MutableList(results.first { it.code==code }.laps.coerceIn(0,200)) { 0 }
        for(lap in laps[num].orEmpty()) {
            val index=lap.number("lap_number")-1
            val start=lap.millis("date_start") ?: continue
            val duration=lap.field("lap_duration").toDoubleOrNull() ?: continue
            if(index in points.indices) points[index]=times.lastOrNull { it.first<=start+(duration*1000).toLong() }?.second ?: 0
        }
        if(points.none { it>0 }) null else code to points
    }.toMap()
    return ClassificationFeed(results,order=order,tyres=tyres)
}
