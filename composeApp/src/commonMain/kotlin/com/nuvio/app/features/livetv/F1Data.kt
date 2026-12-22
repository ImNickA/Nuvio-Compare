package com.nuvio.app.features.livetv

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import nuvio.composeapp.generated.resources.Res
import kotlin.time.Instant

// Static F1 data for the 2026 season and the 2027 forecast. Built by f1-design/build-notes/export.py
// from OpenF1, Jolpica, MultiViewer, Open-Meteo and Wikipedia race reports.
internal class F1Lap(val seconds:Float,val points:List<Offset>,val speed:List<Float>,val height:List<Float>)
internal class F1Corner(val label:String,val at:Offset,val angle:Float)
internal class F1Win(val year:Int,val driver:String,val teamName:String,val grid:Int,val team:String)
internal class F1Track(val name:String,val metres:Int,val outline:List<Offset>,val lap:F1Lap?,val rotation:Float,
    val corners:List<F1Corner>,val type:String?,val trap:String?,val wins:List<F1Win>)
internal class F1Result(val code:String,val team:String,val pos:Int,val grid:Int,val time:String,val points:String,val laps:Int,val best:String)
internal class F1Quali(val code:String,val team:String,val pos:Int,val times:List<String?>)
internal class F1Sprint(val code:String,val team:String,val pos:Int,val grid:String,val time:String,val points:String)
internal class F1Stint(val from:Int,val to:Int,val tyre:String)
internal class F1Event(val round:Int,val session:String,val code:String,val score:Int,val note:String,val url:String,val kind:String)
internal class F1Past(val year:Int,val safety:Int,val virtual:Int,val red:Int,val overtakes:Int,val wet:Boolean,val winnerGrid:Int)
internal class F1Odds(val safety:Float,val any:Float,val red:Float,val overtakes:List<Int>,val pits:Float,val out:Float,
    val rain:Float,val past:List<F1Past>,val lat:String,val lon:String)

internal class F1Store(root:JsonObject) {
    val tracks=root.obj("circ").mapValues { (_,v) -> track(v.jsonObject) }
    val results=root.obj("book").rounds { r -> F1Result(r.s(0),r.s(1),r.i(2),r.i(3),r.s(4),r.s(5),r.i(6),r.s(9)) }
    val quali=root.obj("qual").rounds { r -> F1Quali(r.s(0),r.s(1),r.i(2),(3..5).map { r.getOrNull(it)?.text()?.ifBlank { null } }) }
    val sprints=root.obj("spr").rounds { r -> F1Sprint(r.s(0),r.s(1),r.i(2),r.s(3),r.s(4),r.s(5)) }
    val stints=root.obj("st").entries.associate { (k,v) -> k.toInt() to v.jsonObject.mapValues { (_,s) ->
        s.jsonArray.map { it.jsonArray.let { q -> F1Stint(q.i(0),q.i(1),q.s(2)) } } } }
    val order=root.obj("order").entries.associate { (k,v) -> k.toInt() to v.jsonObject.mapValues { (_,s) -> s.jsonArray.map { it.text()?.toIntOrNull() ?: 0 } } }
    val luck=root["luck"]!!.jsonArray.map { it.jsonArray.let { e -> F1Event(e.i(0),e.s(1),e.s(2),e.i(3),e.s(4),e.s(5),e.s(6)) } }
    private val byDriver=luck.groupBy { it.code to it.round }
    private val pred=root.obj("pred")
    val odds=pred.obj("r").entries.associate { (k,v) -> k.toInt() to v.jsonObject.let { o ->
        F1Odds(o.f("sc"),o.f("any"),o.f("red"),o["ov"]!!.jsonArray.map { it.text()!!.toInt() },o.f("pit"),o.f("out"),o.f("rain"),
            o["h"]!!.jsonArray.map { it.jsonArray.let { h -> F1Past(h.i(0),h.i(1),h.i(2),h.i(3),h.i(4),h.i(5)==1,h.i(6)) } },o.t("lat"),o.t("lon")) } }
    val wetRed=pred.obj("wet").floats("red")
    val wetPit=pred.obj("wet").floats("pit")
    val safetyLeft=pred.floats("live")
    val racesUsed=pred.t("n").toInt()
    val poleWins=pred.t("pole").toInt()

    fun events(code:String,round:Int,off:Set<String>)=byDriver[code to round].orEmpty().filter { e -> luckKinds.none { it.first in off && e.kind in it.second } }
    fun team(code:String,round:Int)=(round downTo 1).firstNotNullOfOrNull { r -> results[r]?.firstOrNull { it.code==code }?.team }
        ?: (round..23).firstNotNullOfOrNull { r -> results[r]?.firstOrNull { it.code==code }?.team }.orEmpty()
    /** Running total after each round, starting at zero before the season. */
    fun line(code:String,limit:Int,off:Set<String>)=(1..limit).runningFold(0) { sum,r -> sum+events(code,r,off).sumOf { it.score } }

    private fun track(o:JsonObject):F1Track {
        val lap=(o["lap"] as? JsonObject)?.let { l -> F1Lap(l.f("d"),l["p"]!!.jsonArray.map { p -> Offset(p.jsonArray.f(0),-p.jsonArray.f(1)) },l.floats("v"),l.floats("z")) }
        val outline=o.t("o").split(' ').map { Offset(it.substringBefore(',').toFloat(),it.substringAfter(',').toFloat()) }
        return F1Track(o.t("n"),o.t("m").toInt(),outline,lap,o["rot"]?.text()?.toFloatOrNull() ?: 0f,
            (o["c"] as? JsonArray).orEmpty().map { it.jsonArray.let { c -> F1Corner(c.s(0),Offset(c.f(1),-c.f(2)),c.f(3)) } },
            o["type"]?.text(),o["trap"]?.text(),
            (o["w"] as? JsonArray).orEmpty().map { it.jsonArray.let { w -> F1Win(w.i(0),w.s(2),w.s(3),w.i(4),w.s(5)) } })
    }
    companion object {
        private var cached:F1Store?=null
        suspend fun load()=cached ?: F1Store(Json.parseToJsonElement(Res.readBytes("files/f1data.json").decodeToString()).jsonObject).also { cached=it }
    }
}
private fun JsonElement.text()=(this as? JsonPrimitive)?.contentOrNull
private fun JsonObject.obj(k:String)=getValue(k).jsonObject
private fun JsonObject.t(k:String)=getValue(k).text().orEmpty()
private fun JsonObject.f(k:String)=t(k).toFloat()
private fun JsonObject.floats(k:String)=getValue(k).jsonArray.map { it.text()!!.toFloat() }
private fun JsonArray.s(i:Int)=getOrNull(i)?.text().orEmpty()
private fun JsonArray.i(i:Int)=s(i).toDoubleOrNull()?.toInt() ?: 0
private fun JsonArray.f(i:Int)=s(i).toFloatOrNull() ?: 0f
private fun <T> JsonObject.rounds(row:(JsonArray)->T)=entries.associate { (k,v) -> k.toInt() to v.jsonArray.map { row(it.jsonArray) } }

internal val luckKinds=listOf(
    "Breakdowns" to setOf("Failure","DNS","Car problem"),"Hit by others" to setOf("Contact"),"Safety car timing" to setOf("Timing"),
    "Slow stops" to setOf("Pit stop"),"Qualifying" to setOf("Impeded","Red flag"),"Places inherited" to setOf("Inherited"))

/** Field colour and three kerb colours. A design choice for each place, not official branding. */
internal class F1Look(field:Long,a:Long,b:Long,c:Long) {
    val field=Color(0xFF000000 or field)
    val kerb=listOf(a,b,c).map { Color(0xFF000000 or it) }
}
private val looks=mapOf(
    "Melbourne" to F1Look(0x0b5f6b,0xf2c230,0x0b7a4b,0xffffff),"Shanghai" to F1Look(0xa3161f,0xffd23f,0xffffff,0xffd23f),
    "Suzuka" to F1Look(0xa02f57,0xffffff,0xe8304a,0xffffff),"Miami" to F1Look(0x00737a,0xff6fa8,0xffffff,0x35d6d0),
    "Montreal" to F1Look(0x17548c,0xe8343a,0xffffff,0xe8343a),"Monaco" to F1Look(0x0a5fae,0xe5202e,0xffffff,0xe5202e),
    "Barcelona" to F1Look(0xa83e18,0xffcf33,0xd3202f,0xffcf33),"Spielberg" to F1Look(0x2d6a2f,0xe5202e,0xffffff,0xe5202e),
    "Silverstone" to F1Look(0x1d3b7a,0xe5202e,0xffffff,0x2c62d6),"Spa Francorchamps" to F1Look(0x1f5138,0xffd21f,0xe5202e,0x111111),
    "Budapest" to F1Look(0x81450f,0xce2939,0xffffff,0x3b9b55),"Zandvoort" to F1Look(0xb34a08,0xffffff,0x1d4fa3,0xe5202e),
    "Monza" to F1Look(0x11603a,0x1a9a55,0xffffff,0xd3202f),"Madrid" to F1Look(0x6a1f63,0xffcf33,0xe5202e,0xffcf33),
    "Baku" to F1Look(0x00697a,0x00a3c4,0xe5202e,0x39a85a),"Sepang" to F1Look(0x735500,0xffd100,0xd3202f,0xffffff),
    "Singapore" to F1Look(0x3a2a80,0xff4a4a,0xffffff,0xff4a4a),"Austin" to F1Look(0x98370f,0xe5202e,0xffffff,0x1f4fd0),
    "Mexico City" to F1Look(0xa11a6b,0x17945a,0xffffff,0xe5202e),"São Paulo" to F1Look(0x1c6b1e,0xffd91a,0x1b8f3a,0x2456b8),
    "Las Vegas" to F1Look(0x5a1591,0xffce3a,0xff3da5,0x36c5f0),"Lusail" to F1Look(0x7b1238,0xffffff,0xb5305a,0xffffff),
    "Yas Marina" to F1Look(0x14506e,0xe9c46a,0xffffff,0x3bb0c9),"Sakhir" to F1Look(0x8f3f2b,0xe5202e,0xffffff,0xe5202e),
    "Jeddah" to F1Look(0x0e6b5e,0xffffff,0x3ec28f,0xffffff),"Portimão" to F1Look(0x1b6a4a,0xe5202e,0xffffff,0x2aa35b),
    "Istanbul" to F1Look(0x9e1b32,0xffffff,0x3fc1c9,0xffffff))
internal val luckLook=F1Look(0x4b2142,0xf3c9e4,0x8a3f79,0xf3c9e4)
internal fun lookOf(track:String)=looks[track] ?: F1Look(0x00697a,0xe5202e,0xffffff,0xe5202e)

private val teams=mapOf("mercedes" to ("Mercedes" to 0xFF27e3beL),"mclaren" to ("McLaren" to 0xFFff961bL),"ferrari" to ("Ferrari" to 0xFFff4250L),
    "red_bull" to ("Red Bull" to 0xFF628affL),"alpine" to ("Alpine" to 0xFFff9bc9L),"aston_martin" to ("Aston Martin" to 0xFF24a487L),
    "rb" to ("Racing Bulls" to 0xFF93c6ffL),"williams" to ("Williams" to 0xFF20b4ffL),"audi" to ("Audi" to 0xFFe8694aL),
    "haas" to ("Haas" to 0xFFbecdd4L),"cadillac" to ("Cadillac" to 0xFFd5c4a3L))
internal fun f1TeamName(team:String)=teams[team]?.first ?: team
internal fun f1TeamColor(team:String)=Color(teams[team]?.second ?: 0xFFCCCCCC)
internal fun tyreColor(t:String)=Color(when(t) { "S"->0xFFff5a4f; "M"->0xFFffd12e; "H"->0xFFf1f1ee; "I"->0xFF4fc163; "W"->0xFF4d9bff; else->0xFF8d9296 })
internal fun tyreName(t:String)=when(t) { "S"->"Soft"; "M"->"Medium"; "H"->"Hard"; "I"->"Intermediate"; "W"->"Wet"; else->"Unknown" }
internal fun f1Name(code:String)=entries26[code]?.first ?: code
internal fun signed(n:Int)=if(n>0) "+$n" else if(n<0) "−${-n}" else "0"
internal fun percent(v:Float)="${(v*100+.5f).toInt()}%"

internal enum class When { Next,Live,Past }
internal fun sessionEnd(name:String,start:Long)=start+when(name) { "Race"->120L; "Sprint qualifying"->44L; else->60L }*60000L
internal fun phase(s:Pair<String,Long>,now:Long)=if(now>=sessionEnd(s.first,s.second)) When.Past else if(now>=s.second) When.Live else When.Next
private fun at(t:Long)=Instant.fromEpochMilliseconds(t).toLocalDateTime(TimeZone.currentSystemDefault())
private fun String.title()=lowercase().replaceFirstChar { it.uppercase() }
internal fun clock(t:Long)=at(t).let { "${it.hour.toString().padStart(2,'0')}:${it.minute.toString().padStart(2,'0')}" }
internal fun shortDay(t:Long)=at(t).let { "${it.day} ${it.month.name.take(3).title()}" }
internal fun weekday(t:Long)=at(t).dayOfWeek.name.title()
internal fun longDay(t:Long)=at(t).let { "${weekday(t)} ${it.day} ${it.month.name.title()}" }

/** The session that is on by the schedule, or the next one within the hour. */
internal class OnNow(val gp:GP,val session:Pair<String,Long>,val live:Boolean)
internal fun onNow(now:Long):OnNow? {
    for(gp in grandsPrix) for(s in gp.sessions) {
        if(phase(s,now)==When.Live) return OnNow(gp,s,true)
        if(s.second>now && s.second-now<3600000L && !s.first.startsWith("Practice")) return OnNow(gp,s,false)
    }
    return null
}
