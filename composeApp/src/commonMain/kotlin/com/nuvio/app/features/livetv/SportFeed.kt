package com.nuvio.app.features.livetv

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.coroutines.*
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.math.abs
import kotlin.time.Instant

// Football and tennis come from ESPN's public site feed. It needs no key, but it is undocumented and could change.
private const val espn="https://site.api.espn.com/apis/site/v2/sports/"

internal class Side(val id:String,val name:String,val short:String,val color:Color,val score:String)
internal class Moment(val minute:Int,val label:String,val player:String,val home:Boolean,val kind:Char)
internal class Match(val id:String,val comp:String,val start:Long,val state:When,val clock:String,val status:String,val off:String?,
    val home:Side,val away:Side,val venue:String,val moments:List<Moment>)
internal class TableRow(val name:String,val place:Int,val played:String,val won:String,val drawn:String,val lost:String,val difference:String,val points:String,val mark:Color?,val meaning:String?)

internal class Player(val name:String,val short:String,val seed:Int?,val country:String,val sets:List<Pair<Int,Int?>>,val won:Boolean)
internal class Rubber(val id:String,val start:Long,val state:When,val round:String,val court:String,val kind:String,val how:String,val a:Player,val b:Player)
internal const val undecided="To be decided"
internal class Ranked(val place:Int,val name:String,val points:Int)

private fun JsonElement?.go(vararg path:Any):JsonElement? = path.fold(this) { e,k -> when(k) { is Int->(e as? JsonArray)?.getOrNull(k); else->(e as? JsonObject)?.get(k as String) } }
private fun JsonElement?.str(vararg path:Any)=(go(*path) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonElement?.list(vararg path:Any)=(go(*path) as? JsonArray).orEmpty()
private fun JsonElement?.yes(k:String)=str(k)=="true"
private fun hex(s:String,other:Long)=Color(0xFF000000 or (s.removePrefix("#").toLongOrNull(16) ?: other))
/** Pure white, black and neon shirts are toned down so they work as large areas on a dark page. */
private fun kit(c:Color)=if(maxOf(c.red,c.green,c.blue)>.9f && minOf(c.red,c.green,c.blue)<.15f && c.luminance()<.4f) lerp(c,Color(0xFF1A2230),.24f) else if(c.luminance()>.8f) Color(0xFFD9DDDF) else if(c.luminance()<.012f) Color(0xFF30353A) else c
private fun time(s:String)=try { Instant.parse(if(s.length==17) s.dropLast(1)+":00Z" else s).toEpochMilliseconds() } catch(_:Exception) { 0L }
private fun state(s:String)=when(s) { "in"->When.Live; "post"->When.Past; else->When.Next }
private fun apart(a:Color,b:Color)=abs(a.red-b.red)+abs(a.green-b.green)+abs(a.blue-b.blue)

/** ESPN files matches under the US Eastern date. */
internal fun feedDay(t:Long)=Instant.fromEpochMilliseconds(t-5*3600000L).toLocalDateTime(TimeZone.UTC).date.toString().replace("-","")
private suspend fun json(url:String)=withContext(Dispatchers.Default) { Json.parseToJsonElement(fetchAddonResponseText(url,true)) }

internal suspend fun footballMatches(comp:String,dates:String):List<Match> {
    val root=json("${espn}soccer/$comp/scoreboard?dates=$dates&limit=200")
    return root.list("events").mapNotNull { match(comp,it) }.sortedBy { it.start }
}
private fun match(comp:String,e:JsonElement):Match? {
    val c=e.go("competitions",0) ?: return null
    val teams=c.list("competitors")
    val h=teams.firstOrNull { it.str("homeAway")=="home" } ?: return null
    val a=teams.firstOrNull { it.str("homeAway")=="away" } ?: return null
    fun side(t:JsonElement,color:Color)=Side(t.str("team","id"),t.str("team","displayName"),t.str("team","shortDisplayName").ifBlank { t.str("team","displayName") },color,t.str("score"))
    val home=kit(hex(h.str("team","color"),0x2f6f4f))
    val away=listOf(hex(a.str("team","color"),0x8a2f3b),hex(a.str("team","alternateColor"),0x24476b),Color(0xFF24476B)).map(::kit).let { l -> l.firstOrNull { apart(it,home)>.55f } ?: l.last() }
    val type=c.go("status","type") ?: e.go("status","type")
    val name=type.str("name")
    val clock=c.str("status","displayClock")
    return Match(e.str("id"),comp,time(e.str("date")),state(type.str("state")),clock,type.str("shortDetail").ifBlank { type.str("description") },
        listOf("POSTPONED","CANCELED","ABANDONED","SUSPENDED","DELAYED").firstOrNull { it in name }?.let { it.lowercase().replaceFirstChar { c -> c.uppercase() }.replace("Canceled","Cancelled") },
        side(h,home),side(a,away),listOf(c.str("venue","fullName"),c.str("venue","address","city")).filter { it.isNotBlank() }.distinct().joinToString(", "),
        c.list("details").mapNotNull { d ->
            val kind=when { d.yes("shootout")->return@mapNotNull null; d.yes("scoringPlay")->'g'; d.yes("redCard")->'r'; d.yes("yellowCard")->'y'; else->return@mapNotNull null }
            Moment(((d.str("clock","value").toFloatOrNull() ?: 0f)/60f).toInt(),d.str("clock","displayValue"),
                d.str("athletesInvolved",0,"shortName")+(if(d.yes("ownGoal")) " (own goal)" else if(d.yes("penaltyKick")) " (pen)" else ""),d.str("team","id")==h.str("team","id"),kind)
        })
}
internal suspend fun footballTable(comp:String):List<Pair<String,List<TableRow>>> {
    val root=json("https://site.api.espn.com/apis/v2/sports/soccer/$comp/standings")
    return root.list("children").map { g -> g.str("name") to g.list("standings","entries").mapIndexed { i,r ->
        fun v(k:String)=r.list("stats").firstOrNull { it.str("name")==k }.str("displayValue")
        TableRow(r.str("team","displayName"),v("rank").toIntOrNull() ?: (i+1),v("gamesPlayed"),v("wins"),v("ties"),v("losses"),v("pointDifferential"),v("points"),
            r.str("note","color").ifBlank { null }?.let { hex(it,0x888888) },r.str("note","description").ifBlank { null })
    }.sortedBy { it.place } }.filter { it.second.isNotEmpty() }
}

internal suspend fun tennisMatches(tour:Tour,men:Boolean,day:Long):List<Rubber> {
    val events=json("${espn}tennis/${if(men) "atp" else "wta"}/scoreboard?dates=${feedDay(day)}").list("events")
    val event=events.firstOrNull { it.str("id")==tour.id } ?: events.firstOrNull { it.str("name")==tour.name } ?: return emptyList()
    return event.list("groupings").flatMap { g -> val kind=g.str("grouping","slug"); g.list("competitions").mapNotNull { rubber(kind,it) } }.sortedBy { it.start }
}
private fun rubber(kind:String,c:JsonElement):Rubber? {
    val two=c.list("competitors").sortedBy { it.str("order") }
    if(two.size<2) return null
    fun player(p:JsonElement):Player {
        val one=p.go("athlete") ?: p.go("roster")
        val name=one.str("displayName").let { if(it.isBlank() || it=="TBD") undecided else it }
        return Player(name,if(name==undecided) name else one.str("shortName").ifBlank { one.str("shortDisplayName") }.ifBlank { name },
            p.str("curatedRank","current").toIntOrNull()?.takeIf { it in 1..32 },one.str("flag","alt"),
            p.list("linescores").map { (it.str("value").toFloatOrNull() ?: 0f).toInt() to it.str("tiebreak").toIntOrNull() },p.yes("winner"))
    }
    val how=c.str("status","type","name").let { if("RETIRED" in it) "Retired" else if("WALKOVER" in it) "Walkover" else "" }
    return Rubber(c.str("id"),time(c.str("date")),state(c.str("status","type","state")),c.str("round","displayName"),c.str("venue","court"),kind,how,player(two[0]),player(two[1]))
}
internal suspend fun tennisRanking(men:Boolean):List<Ranked> =
    json("${espn}tennis/${if(men) "atp" else "wta"}/rankings").list("rankings",0,"ranks").mapNotNull { r ->
        Ranked(r.str("current").toIntOrNull() ?: return@mapNotNull null,r.str("athlete","displayName"),(r.str("points").toFloatOrNull() ?: 0f).toInt()) }.sortedBy { it.place }
