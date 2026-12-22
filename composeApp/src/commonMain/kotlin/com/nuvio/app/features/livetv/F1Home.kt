package com.nuvio.app.features.livetv

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.nuvio.app.features.addons.fetchAddonResponseText
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.*

/** Which results have been opened. Kept in memory only, so everything is sealed again after a restart. */
private class Seals { val feeds=mutableMapOf<String,ClassificationFeed>(); val open=mutableStateListOf<String>(); fun key(gp:GP,k:String)="${gp.season}-${gp.round}-$k"
    fun isOpen(gp:GP,k:String)=key(gp,k) in open }

@Composable internal fun F1Home(now:Long,index:Int,onIndex:(Int)->Unit,onSport:(Int)->Unit,onWatchLive:()->Unit,
    onReplay:(Int,String,String)->Unit,scroll:Flow<Unit>,weekendExtras:@Composable ()->Unit={}) {
    val store by produceState<F1Store?>(null) { value=withContext(Dispatchers.Default) { F1Store.load() } }
    var luck by rememberSaveable { mutableStateOf(false) }
    val seals=remember { Seals() }
    val on=onNow(now)
    Column(Modifier.fillMaxSize().background(tar)) {
        if(on!=null) {
            val minutes=kotlin.math.abs(now-on.session.second)/60000
            LiveBanner("${on.gp.title} ${on.session.first.lowercase()} ${if(on.live) "is scheduled now" else "starts in $minutes min"}",
                if(on.live) "Scheduled start was $minutes min ago" else "Starts at ${clock(on.session.second)}",on.live,onWatchLive)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide=maxWidth>820.dp
            val data=store
            if(data==null) Box(Modifier.fillMaxSize().background(lookOf(grandsPrix[index].track).field))
            else if(luck) LuckPage(data,wide,on==null,onSport) { luck=false }
            else RacePage(data,now,index,onIndex,wide,on==null,onSport,{ luck=true },onWatchLive,onReplay,seals,scroll,weekendExtras)
        }
    }
}

private val sections=listOf("Weekend","Forecast","Sprint","Qualifying","Race","Grid to finish","Tyre strategy","Past winners")

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun RacePage(data:F1Store,now:Long,index:Int,onIndex:(Int)->Unit,wide:Boolean,inset:Boolean,onSport:(Int)->Unit,onLuck:()->Unit,
    onWatchLive:()->Unit,onReplay:(Int,String,String)->Unit,seals:Seals,scroll:Flow<Unit>,extras:@Composable ()->Unit) {
    val gp=grandsPrix[index]
    val look=lookOf(gp.track)
    val list=rememberLazyListState()
    val strip=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var tab by rememberSaveable { mutableStateOf("Weekend") }
    val tabs=sections.filter { (it!="Forecast" || gp.season==2027) && (it!="Sprint" || gp.sessions.any { s -> s.first=="Sprint" }) }
    if(tab !in tabs) tab="Weekend"
    fun open(t:String) { tab=t; scope.launch { if(list.firstVisibleItemIndex<2) list.animateScrollToItem(2) } }
    LaunchedEffect(scroll) { scroll.collect { list.animateScrollToItem(0) } }
    LaunchedEffect(index) { strip.animateScrollToItem((index-3).coerceAtLeast(0)) }
    LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=130.dp)) {
        item { Hero(data,gp,look,now,wide,inset,seals,onSport,onLuck,onReplay,::open) }
        item {
            LazyRow(Modifier.fillMaxWidth().background(tar),state=strip,contentPadding=PaddingValues(horizontal=26.dp,vertical=9.dp),verticalAlignment=Alignment.CenterVertically) {
                itemsIndexed(grandsPrix) { i,g ->
                    if(i==0 || grandsPrix[i-1].season!=g.season) T(g.season.toString(),26,black,modifier=Modifier.padding(horizontal=10.dp))
                    val past=phase(g.sessions.last(),now)==When.Past
                    val next=!past && grandsPrix.indexOfFirst { phase(it.sessions.last(),now)!=When.Past }==i
                    Column(Modifier.width(90.dp).clip(RoundedCornerShape(8.dp)).background(if(i==index) look.field else Color.Transparent).clickable { onIndex(i) }.padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        data.tracks[g.track]?.let { MiniTrack(it,if(i==index) Color.White else if(past) Color(0xFF62676B) else Color(0xFF8D9296),if(i==index) 3.4.dp else 2.4.dp,Modifier.size(58.dp,38.dp)) }
                        T(g.track.removeSuffix(" Francorchamps"),13,bold,lines=1)
                        T(if(next) (if(g.sessions.any { phase(it,now)==When.Live }) "Scheduled" else "Next up") else shortDay(g.start),13,color=if(i==index) Color.White else dim,lines=1)
                    }
                }
            }
        }
        stickyHeader {
            Tabs(tabs,tab,{ Kerb(look.kerb,4.dp) }) { tab=it }
        }
        item(key="section") {
            Box(Modifier.fillMaxWidth().padding(horizontal=28.dp,vertical=24.dp)) {
                @Composable fun gate(kind:String,body:@Composable (ClassificationFeed)->Unit) = Gate(gp,kind,now,data,seals,look,body)
                when(tab) {
                    "Weekend" -> Column { Weekend(data,gp,look,now,wide,onWatchLive,onReplay) { open("Forecast") }; Spacer(Modifier.height(20.dp)); extras() }
                    "Forecast" -> Forecast(data,gp,look,now,wide,seals)
                    "Sprint" -> gate("Sprint") { SprintResult(it.sprint) { seals.open-=seals.key(gp,"Sprint") } }
                    "Qualifying" -> gate("Qualifying") { QualiResult(it.quali,look) { seals.open-=seals.key(gp,"Qualifying") } }
                    "Race" -> gate("Race") { RaceResult(data,gp,wide,it) { seals.open-=seals.key(gp,"Race") } }
                    "Grid to finish" -> gate("Race") { GridChange(it.results,wide) { seals.open-=seals.key(gp,"Race") } }
                    "Tyre strategy" -> gate("Race") { Tyres(it) { seals.open-=seals.key(gp,"Race") } }
                    else -> Winners(data,gp,wide,seals)
                }
            }
        }
    }
}

@Composable private fun Hero(data:F1Store,gp:GP,look:F1Look,now:Long,wide:Boolean,inset:Boolean,seals:Seals,onSport:(Int)->Unit,onLuck:()->Unit,onReplay:(Int,String,String)->Unit,open:(String)->Unit) {
    val track=data.tracks.getValue(gp.track)
    val lap=rememberLap(track)
    val next=gp.sessions.firstOrNull { phase(it,now)!=When.Past }
    val live=next!=null && phase(next,now)==When.Live
    var tracking by remember(gp,next,live) { mutableStateOf(false) }
    val positions=remember(gp,next) { mutableStateOf<Map<String,Float>>(emptyMap()) }
    if(tracking && live) DisposableEffect(gp,next) {
        val stop=watchSplits(next.second,next.first) { raw ->
            positions.value=raw.split(',').mapNotNull { item ->
                val code=item.substringBefore('=')
                val progress=item.substringAfter('=').toFloatOrNull()
                if(code.length==3 && progress!=null && progress in 0f..1f) code to progress else null
            }.toMap()
        }
        onDispose { stop(); positions.value=emptyMap() }
    }
    @Composable fun words(modifier:Modifier) = Column(modifier) {
        T("${gp.title} Grand Prix",46,black)
        Spacer(Modifier.height(10.dp))
        T(track.name,16,FontWeight.Medium)
        T("${shortDay(gp.sessions.first().second)} to ${shortDay(gp.start)} ${gp.season}, round ${gp.round}${if(gp.sessions.any { it.first=="Sprint" }) ", sprint weekend" else ""}",16,FontWeight.Medium)
        Spacer(if(wide) Modifier.weight(1f) else Modifier.height(24.dp))
        if(next==null) {
            T(if(gp.season==2026) "Finished" else "Scheduled sessions ended",27,black)
            T(if(seals.isOpen(gp,"Race")) "You’ve opened this race." else "Results stay sealed until you open them.")
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                archive2026[gp.round to "Race"]?.takeIf { gp.season==2026 }?.let { slug -> Btn("▶  Watch the replay",Color.White,tar,tall=true) { onReplay(gp.round,"Race",slug) } }
                if(!seals.isOpen(gp,"Race")) Btn("Results",Color.Black.copy(.3f),tall=true) { open("Race") }
            }
        } else if(live) {
            T("${next.first} scheduled now",31,black)
            T(when {
                !tracking -> "Scheduled start · ${clock(next.second)}"
                positions.value.isEmpty() -> "Waiting for fresh timing splits…"
                else -> "Estimated from timing splits · ${positions.value.size} cars"
            })
            Spacer(Modifier.height(12.dp))
            Btn(if(tracking) "Hide estimates" else "Show estimated positions",Color.White,tar) { tracking=!tracking }
        } else {
            val m=(next.second-now)/60000; val d=m/1440; val h=m%1440/60
            T(if(d>0) "$d day${if(d>1) "s" else ""}${if(d<14) " $h h" else ""}" else "$h h ${(m%60).toString().padStart(2,'0')} min",31,black)
            T("until ${next.first.lowercase()}, ${weekday(next.second)} at ${clock(next.second)} your time")
        }
        Spacer(Modifier.height(18.dp))
    }
    @Composable fun numbers(modifier:Modifier) = Row(modifier,horizontalArrangement=Arrangement.spacedBy(28.dp)) {
        val l=track.lap
        if(l==null) T("No timed lap for this circuit yet, so the car runs at a steady pace.",14)
        else {
            val kph by remember(l) { derivedStateOf { l.speedAt(lap.value) } }
            val tenths=(l.seconds*10+.5f).toInt()
            listOf("$kph" to "km/h, estimated","${tenths/600}:${(tenths/10%60).toString().padStart(2,'0')}.${tenths%10}" to "this racing lap","${(l.height.max()+.5f).toInt()} m" to "rise and fall").forEach { (a,b) -> Column { T(a,25,black); T(b,13) } }
        }
    }
    Column(Modifier.fillMaxWidth().background(look.field)) {
        SportBar(0,inset,onSport) { Switch(listOf("Races","Driver luck"),0) { if(it==1) onLuck() } }
        if(wide) Row(Modifier.fillMaxWidth().height(380.dp)) {
            words(Modifier.width(416.dp).fillMaxHeight().padding(start=28.dp,top=18.dp))
            TrackHero(track,lap,Modifier.weight(1f).fillMaxHeight(),if(tracking) positions else null)
        } else {
            words(Modifier.fillMaxWidth().padding(horizontal=28.dp,vertical=18.dp))
            TrackHero(track,lap,Modifier.fillMaxWidth().height(340.dp),if(tracking) positions else null)
        }
        if(!tracking) Column(Modifier.background(Color.Black.copy(.2f))) {
            if(wide) Row(Modifier.fillMaxWidth().height(104.dp),verticalAlignment=Alignment.CenterVertically) {
                numbers(Modifier.width(416.dp).padding(start=28.dp))
                track.lap?.let { LapProfile(it,lap,Modifier.weight(1f).fillMaxHeight()) }
            } else {
                numbers(Modifier.padding(start=28.dp,top=14.dp,end=28.dp,bottom=6.dp))
                track.lap?.let { LapProfile(it,lap,Modifier.fillMaxWidth().height(104.dp)) }
            }
        }
        Kerb(look.kerb,10.dp)
    }
}

@Composable private fun Gate(gp:GP,kind:String,now:Long,data:F1Store,seals:Seals,look:F1Look,body:@Composable (ClassificationFeed)->Unit) {
    val s=gp.sessions.first { it.first==kind }

    when {
        phase(s,now)!=When.Past -> Column { Heading("${if(kind=="Race") "The race" else kind} hasn’t finished yet"); T("$kind starts ${longDay(s.second)} at ${clock(s.second)}.",color=dim) }
        seals.isOpen(gp,kind) -> key(gp,kind) {
            var attempt by remember { mutableIntStateOf(0) }
            val id=seals.key(gp,kind)
            var busy by remember { mutableStateOf(true) }
            var feed by remember { mutableStateOf(seals.feeds[id]) }
            LaunchedEffect(attempt) {
                busy=true
                val r=gp.round
                if(feed==null) feed=if(gp.season==2026) ClassificationFeed(data.results[r].orEmpty(),data.quali[r].orEmpty(),
                    data.sprints[r].orEmpty(),data.order[r].orEmpty(),data.stints[r].orEmpty())
                else try {
                    withContext(Dispatchers.Default) { classification(gp,kind) }.also { seals.feeds[id]=it }
                } catch(e:Exception) { currentCoroutineContext().ensureActive(); null }
                busy=false
            }
            val current=feed
            when {
                busy -> T("Checking classification…",color=dim)
                current==null || when(kind) { "Sprint"->current.sprint.isEmpty(); "Qualifying"->current.quali.isEmpty(); else->current.results.isEmpty() } -> Column {
                    T("No classification available yet. Publication can take a while.",color=dim)
                    Btn("Retry") { attempt++ }
                    Btn("Hide") { seals.open-=id }
                }
                else -> Column {
                    body(current)
                    if(gp.season!=2026) Btn("Refresh from Jolpica and OpenF1") { seals.feeds.remove(id); feed=null; attempt++ }
                }
            }
        }
        else -> Sealed(when(kind) { "Race"->"The race is sealed"; "Sprint"->"The sprint is sealed"; else->"Qualifying is sealed" },
            when(kind) { "Race"->"Opens the result, starting grid, tyre strategy and luck for this race. The grid gives away most of qualifying."
                "Sprint"->"Opens the sprint result only."; else->"Opens the qualifying order and lap times. The race stays sealed." },
            when(kind) { "Race"->"Reveal the race"; "Sprint"->"Reveal the sprint"; else->"Reveal qualifying" },look.field,look.kerb) { seals.open+=seals.key(gp,kind) }
    }
}

/** Five start lights come on one by one, then go out and the result opens. */
@Composable private fun Sealed(title:String,text:String,action:String,fill:Color,kerb:List<Color>,open:()->Unit) {
    var lit by remember(title) { mutableIntStateOf(0) }
    var going by remember(title) { mutableStateOf(false) }
    LaunchedEffect(going) { if(going) { for(i in 1..5) { lit=i; delay(85) }; delay(200); lit=0; delay(130); open() } }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tar2),horizontalAlignment=Alignment.CenterHorizontally) {
        Kerb(kerb,14.dp)
        Row(Modifier.padding(top=34.dp,bottom=22.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            repeat(5) { Box(Modifier.size(40.dp).background(if(it<lit) Color(0xFFFF2D20) else Color(0xFF0D0E0F),CircleShape).border(3.dp,if(it<lit) Color.Transparent else Color(0xFF34383C),CircleShape)) }
        }
        T(title,26,black)
        T(text,15,color=dim,modifier=Modifier.widthIn(max=470.dp).padding(horizontal=20.dp,vertical=9.dp),align=TextAlign.Center)
        Btn(action,fill,Color.White,Modifier.padding(top=10.dp,bottom=36.dp),true) { going=true }
    }
}

@Composable private fun Weekend(data:F1Store,gp:GP,look:F1Look,now:Long,wide:Boolean,onLive:()->Unit,onReplay:(Int,String,String)->Unit,forecast:()->Unit) {
    val next=gp.sessions.firstOrNull { phase(it,now)!=When.Past }
    @Composable fun day(title:String,list:List<Pair<String,Long>>,modifier:Modifier) = Column(modifier) {
        T(title,16,bold); Spacer(Modifier.height(8.dp)); Rule(if(next in list) Color.White else rule,3.dp)
        list.forEach { s ->
            val p=phase(s,now); val isNext=s==next
            Row(Modifier.fillMaxWidth().heightIn(min=62.dp).clip(RoundedCornerShape(7.dp)).background(if(isNext) look.field else Color.Transparent).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                T(clock(s.second),23,bold,if(p==When.Past) dim else paper,Modifier.width(74.dp),1)
                T(s.first,15,bold,if(p==When.Past) dim else paper,Modifier.weight(1f))
                val slug=if(gp.season==2026 && p==When.Past) archive2026[gp.round to s.first] else null
                if(p==When.Live) Btn("Watch live",Color.White,tar,click=onLive)
                else if(slug!=null) Btn("Replay") { onReplay(gp.round,s.first,slug) }
                else T(if(p==When.Past) "Finished" else if(isNext) "Next" else "",14)
            }
            Rule()
        }
    }
    val track=data.tracks.getValue(gp.track)
    Column(verticalArrangement=Arrangement.spacedBy(24.dp)) {
        val days=gp.sessions.groupBy { longDay(it.second) }.toList()
        if(wide) Row(horizontalArrangement=Arrangement.spacedBy(26.dp)) { days.forEach { (d,s) -> day(d,s,Modifier.weight(1f)) } }
        else days.forEach { (d,s) -> day(d,s,Modifier.fillMaxWidth()) }
        FlowFacts(listOf("${track.metres/1000}.${(track.metres%1000).toString().padStart(3,'0')} km" to "One lap",
            "${if(gp.track=="Monaco") 78 else kotlin.math.ceil(305000.0/track.metres).toInt()}" to "Laps, about")+
            (if(track.corners.isEmpty()) emptyList() else listOf("${track.corners.size}" to "Corners"))+
            listOfNotNull(track.trap?.let { "$it km/h" to "Fastest speed trap, 2026 race" }))
        val odds=data.odds[gp.round].takeIf { gp.season==2027 && next!=null }
        if(odds!=null) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(look.field).clickable(onClick=forecast).padding(horizontal=20.dp,vertical=15.dp),horizontalArrangement=Arrangement.spacedBy(26.dp),verticalAlignment=Alignment.CenterVertically) {
            listOf(percent(odds.safety) to "safety car","${odds.overtakes[1]}" to "overtakes").forEach { (a,b) -> Row(verticalAlignment=Alignment.CenterVertically) { T(a,27,black); Spacer(Modifier.width(7.dp)); T(b,16) } }
            T("See the forecast  ›",16,bold,modifier=Modifier.weight(1f),align=TextAlign.End)
        }
        T("Times are in this device’s time zone.",14,color=dim)
    }
}
/** Chance of rain in the two race hours, once the race is inside the 16-day forecast. */
private suspend fun rainForecast(o:F1Odds,start:Long):Float? = try {
    val body=fetchAddonResponseText("https://api.open-meteo.com/v1/forecast?latitude=${o.lat}&longitude=${o.lon}&hourly=precipitation_probability&timeformat=unixtime&timezone=UTC&forecast_days=16",true)
    val hourly=Json.parseToJsonElement(body).jsonObject.getValue("hourly").jsonObject
    val times=hourly.getValue("time").jsonArray.map { it.jsonPrimitive.long }
    val rain=hourly.getValue("precipitation_probability").jsonArray.map { it.jsonPrimitive.floatOrNull }
    times.indices.filter { times[it]*1000 in start-1800000..start+5400000 }.mapNotNull { rain[it] }.maxOrNull()?.div(100f)
} catch(e:CancellationException) { throw e } catch(_:Exception) { null }

@Composable private fun Forecast(data:F1Store,gp:GP,look:F1Look,now:Long,wide:Boolean,seals:Seals) {
    val o=data.odds.getValue(gp.round)
    val race=gp.sessions.last()
    val near=race.second-now<16*86400000L && phase(race,now)!=When.Past
    val real by produceState<Float?>(null,gp,near,now/1800000) { if(near) rainForecast(o,race.second)?.let { value=it } }
    var tried by remember(gp) { mutableStateOf<Float?>(null) }
    val rain=tried ?: real ?: o.rain
    fun mix(k:List<Float>)=k[0]*(1-rain)+k[1]*rain
    val live=phase(race,now)==When.Live
    val left=data.safetyLeft[(((now-race.second)/5700000f)*20).toInt().coerceIn(0,19)]*o.safety/data.safetyLeft[0]
    @Composable fun chance(v:Float,title:String,note:String) = Column {
        Row(Modifier.padding(vertical=11.dp)) {
            T(percent(v),40,black,modifier=Modifier.width(118.dp),lines=1)
            Column(Modifier.weight(1f)) {
                T(title,16,bold); Spacer(Modifier.height(7.dp))
                Box(Modifier.fillMaxWidth().height(9.dp).clip(RoundedCornerShape(3.dp)).background(tar3)) { Kerb(look.kerb,9.dp,Modifier.fillMaxWidth(v.coerceIn(0f,1f))) }
                Spacer(Modifier.height(6.dp)); T(note,14,color=dim)
            }
        }
        Rule()
    }
    @Composable fun chances(modifier:Modifier) = Column(modifier) {
        if(live) chance(left,"Safety car still to come","Falls as the race runs, going by the clock. It can’t tell whether one is already out.")
        else chance(o.safety,"At least one safety car",if(o.past.isEmpty()) "No race here since 2023, so this is the average of all circuits." else "Close to a coin toss at almost every circuit.")
        chance(o.any,"Any slowdown: safety car or virtual","Recent races have nearly all had one or the other.")
        chance((o.red*mix(data.wetRed)).coerceAtMost(.9f),"Red flag","Three times as common in the wet.")
        chance(rain,if(tried!=null) "Rain, your example" else "Rain during the race",when { tried!=null->"You set this one."; real!=null->"Live forecast from Open-Meteo."
            near->"Couldn’t load the forecast, so this is typical for these dates."; else->"Typical for these two weeks, 2015 to 2025. The real forecast takes over 16 days before the race." })
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            T("What if it rains?",14); Slider(rain,{ tried=it },Modifier.weight(1f),colors=SliderDefaults.colors(thumbColor=Color.White,activeTrackColor=look.kerb[0],inactiveTrackColor=tar3,activeTickColor=Color.Transparent,inactiveTickColor=Color.Transparent)); if(tried!=null) Btn("Reset") { tried=null }
        }
    }
    val seen=o.past.filter { p -> p.year<2026 || grandsPrix.firstOrNull { it.season==2026 && it.track==gp.track }?.let { seals.isOpen(it,"Race") }==true }
    @Composable fun numbers(modifier:Modifier) = Column(modifier,verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(14.dp)) {
            T("${o.overtakes[1]}",66,black)
            Column { T("overtakes expected",18,bold); T("Usually between ${o.overtakes[0]} and ${o.overtakes[2]}",14,color=dim) }
        }
        val top=maxOf(700,o.overtakes[2])
        Canvas(Modifier.fillMaxWidth().height(30.dp)) {
            fun x(v:Int)=size.width*v/top
            val r=androidx.compose.ui.geometry.CornerRadius(5.dp.toPx())
            drawRoundRect(tar3,cornerRadius=r)
            drawRoundRect(look.field,Offset(x(o.overtakes[0]),0f),androidx.compose.ui.geometry.Size(x(o.overtakes[2]-o.overtakes[0]),size.height),r)
            drawLine(look.kerb[0],Offset(x(o.overtakes[1]),0f),Offset(x(o.overtakes[1]),size.height),4.dp.toPx())
            seen.forEach { drawCircle(tar,8.dp.toPx(),Offset(x(it.overtakes),center.y)); drawCircle(Color.White,6.dp.toPx(),Offset(x(it.overtakes),center.y)) }
        }
        T("${if(seen.isEmpty()) "" else "White dots are past races here. "}Scale runs from 0 to $top. OpenF1’s count includes places swapped during pit stops.",14,color=dim)
        FlowFacts(listOf("${(o.pits*mix(data.wetPit)+.5f).toInt()}" to "Pit stops, all cars","${(o.out+.5f).toInt()}" to "Cars that don’t finish",percent(data.poleWins.toFloat()/data.racesUsed) to "Races won from pole, all circuits"))
        if(o.past.isNotEmpty()) Column {
            Grid(listOf("Here in","Safety cars","Virtual","Red flags","Overtakes","Winner from"),dim,13)
            o.past.reversed().forEach { p -> Rule(); if(p in seen) Grid(listOf("${p.year}${if(p.wet) " wet" else ""}","${p.safety}","${p.virtual}","${p.red}","${p.overtakes}",if(p.winnerGrid>0) "P${p.winnerGrid}" else "Pit lane"))
                else T("${p.year}   Sealed until you reveal that race",15,color=dim,modifier=Modifier.padding(vertical=7.dp)) }
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(20.dp)) {
        T("What this race might do",26,black)
        if(wide) Row(horizontalArrangement=Arrangement.spacedBy(44.dp)) { chances(Modifier.weight(1f)); numbers(Modifier.weight(1f)) }
        else { chances(Modifier.fillMaxWidth()); numbers(Modifier.fillMaxWidth()) }
        Rule(rule,3.dp)
        T("How far to trust this",18,bold)
        T("Tested on 71 races from 2024 to 2026, each time using only earlier races. Overtakes were off by 62 on average, better than the 70 you’d get from one average for every track. Safety cars did no better than the average for every track. Built from ${data.racesUsed} races since 2023.",15,color=dim)
    }
}
@Composable private fun SprintResult(rows:List<F1Sprint>,hide:()->Unit) = Column {
    Heading("Sprint",hide)
    Grid(listOf("","Driver","Team","Grid","Gap","Points"),dim,13)
    rows.forEach { r -> Rule(); Grid(listOf("${r.pos}",r.code,f1TeamName(r.team),if(r.grid=="0") "Pit" else r.grid,r.time.ifBlank { "—" },r.points)) }
}
@Composable private fun QualiResult(rows:List<F1Quali>,look:F1Look,hide:()->Unit) = Column {
    Heading("Qualifying",hide)
    Grid(listOf("","Driver","Team","Q1","Q2","Q3"),dim,13)
    val best=(0..2).map { q -> rows.mapNotNull { it.times.getOrNull(q) }.minOrNull() }
    rows.forEach { r ->
        if(r.pos==11 || r.pos==17) Rule(look.kerb[0],3.dp) else Rule()
        Row(Modifier.fillMaxWidth().padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            T("${r.pos}",15,bold,modifier=Modifier.weight(1f)); CarTag(r.code,f1TeamColor(r.team),Modifier.weight(1f)); T(f1TeamName(r.team),15,color=dim,modifier=Modifier.weight(1f),lines=1)
            r.times.forEachIndexed { q,t -> T(t ?: "",15,if(t!=null && t==best[q]) black else FontWeight.Normal,if(t!=null && t==best[q]) Color(0xFF7FE0A3) else paper,Modifier.weight(1f),1) }
        }
    }
}
@Composable private fun RaceResult(data:F1Store,gp:GP,wide:Boolean,feed:ClassificationFeed,hide:()->Unit) {
    val rows=feed.results
    var focus by remember(gp) { mutableStateOf(rows.first().code) }
    val links=LocalUriHandler.current
    @Composable fun table(modifier:Modifier) = Column(modifier) { rows.forEach { r ->
        Row(Modifier.fillMaxWidth().height(32.dp).background(if(r.code==focus) tar3 else Color.Transparent).clickable { focus=r.code }.padding(horizontal=6.dp),verticalAlignment=Alignment.CenterVertically) {
            T("${r.pos}",15,bold,modifier=Modifier.width(32.dp)); CarTag(r.code,f1TeamColor(r.team),Modifier.width(76.dp))
            val behind=rows.first().laps-r.laps
            T(r.time.ifBlank { if(behind>0) "$behind laps down" else "—" },15,modifier=Modifier.weight(1f),lines=1); T(r.best,15,color=dim,modifier=Modifier.width(76.dp),lines=1); T(r.points,15,bold,modifier=Modifier.width(30.dp),align=TextAlign.End)
        }
        Rule(tar3)
    } }
    Column {
        Heading("Race",hide)
        if(feed.order.isEmpty()) T("Lap positions are unavailable.",color=dim) else T("Tap a driver to follow them. The table includes penalties.",15,color=dim); Spacer(Modifier.height(14.dp))
        if(feed.order.isEmpty()) table(Modifier.fillMaxWidth()) else if(wide) Row(horizontalArrangement=Arrangement.spacedBy(30.dp)) { table(Modifier.width(410.dp)); LapChart(rows,feed.order,focus,Modifier.weight(1f).height(726.dp)) }
        else { table(Modifier.fillMaxWidth()); Spacer(Modifier.height(24.dp)); LapChart(rows,feed.order,focus,Modifier.fillMaxWidth().height(640.dp)) }
        Spacer(Modifier.height(30.dp)); Heading("Luck in this race weekend")
        val luck=data.luck.filter { gp.season==2026 && it.round==gp.round }
        if(luck.isEmpty()) T("No reviewed incidents available.",color=dim)
        luck.forEach { e -> Rule(); Row(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            T(signed(e.score),21,black,modifier=Modifier.width(46.dp)); CarTag(e.code,f1TeamColor(data.team(e.code,gp.round)),Modifier.width(64.dp))
            T((if(e.session=="Race") "" else e.session+". ")+e.note,15,modifier=Modifier.weight(1f)); Btn("Source") { links.openUri(e.url) }
        } }
    }
}
@Composable private fun GridChange(rows:List<F1Result>,wide:Boolean,hide:()->Unit) {
    val moved=rows.filter { it.grid>0 }.sortedByDescending { it.grid-it.pos }
    if(moved.isEmpty()) { Heading("Grid unavailable",hide); return }
    val most=moved.first().let { it.grid-it.pos }
    Column {
        Heading("${moved.filter { it.grid-it.pos==most }.joinToString(" and ") { f1Name(it.code) }} gained most: $most places",hide)
        @Composable fun table(modifier:Modifier) = Column(modifier) { Grid(listOf("Driver","Grid","Finish","Change"),dim,13); moved.forEach { Rule(); Grid(listOf(it.code,"${it.grid}","${it.pos}",signed(it.grid-it.pos))) } }
        if(wide) Row(horizontalArrangement=Arrangement.spacedBy(34.dp)) { GridToFinish(rows,Modifier.weight(1f).height(620.dp)); table(Modifier.width(320.dp)) }
        else { GridToFinish(rows,Modifier.fillMaxWidth().height(600.dp)); Spacer(Modifier.height(22.dp)); table(Modifier.fillMaxWidth()) }
        Spacer(Modifier.height(12.dp)); T("Finish is the official order, so retirements count as lost places and later penalties are included.",14,color=dim)
    }
}
@Composable private fun Tyres(feed:ClassificationFeed,hide:()->Unit) {
    val rows=feed.results; val stints=feed.tyres; val laps=rows.maxOf { it.laps }
    Column {
        Heading("Tyre strategy",hide)
        Row(Modifier.padding(bottom=12.dp),horizontalArrangement=Arrangement.spacedBy(18.dp)) { stints.values.flatten().map { it.tyre }.distinct().forEach { t -> Row(verticalAlignment=Alignment.CenterVertically) { Box(Modifier.size(14.dp).background(tyreColor(t),CircleShape)); Spacer(Modifier.width(7.dp)); T(tyreName(t),14) } } }
        rows.forEach { r ->
            val s=stints[r.code].orEmpty()
            Row(Modifier.fillMaxWidth().height(28.dp),verticalAlignment=Alignment.CenterVertically) {
                CarTag(r.code,f1TeamColor(r.team),Modifier.width(70.dp))
                if(s.isEmpty() || r.laps==0) T(if(r.time.equals("Did not start",true)) "Did not start" else "No stint data",14,color=dim,modifier=Modifier.weight(1f))
                else Row(Modifier.weight(1f).height(20.dp),horizontalArrangement=Arrangement.spacedBy(2.dp)) {
                    s.forEach { q -> val n=(minOf(q.to,laps)-q.from+1).coerceAtLeast(1)
                        Box(Modifier.weight(n.toFloat()).fillMaxHeight().background(tyreColor(q.tyre),RoundedCornerShape(3.dp)).padding(start=6.dp),contentAlignment=Alignment.CenterStart) { if(n>2) T("${q.tyre} $n",12,bold,Color(0xFF141414),lines=1) } }
                    (laps-s.last().to).takeIf { it>0 }?.let { Spacer(Modifier.weight(it.toFloat())) }
                }
                T(if(s.size>1) "${s.size-1} change${if(s.size>2) "s" else ""}" else "",14,color=dim,modifier=Modifier.width(84.dp),align=TextAlign.End)
            }
        }
        Spacer(Modifier.height(12.dp)); T("In finishing order. The number is laps on that set. Tyre changes under a red flag count as a change.",14,color=dim)
    }
}
@Composable private fun Winners(data:F1Store,gp:GP,wide:Boolean,seals:Seals) {
    val all=data.tracks.getValue(gp.track).wins
    val open=grandsPrix.firstOrNull { it.season==2026 && it.track==gp.track }?.let { seals.isOpen(it,"Race") }==true
    val wins=all.filter { it.year<2026 || open }
    val sealed2026=!open && all.any { it.year==2026 }
    if(wins.isEmpty()) { Column { Heading(if(sealed2026) "2026 was the first Grand Prix here" else "No Grand Prix here yet"); if(sealed2026) T("Its winner appears once you reveal that race.",color=dim) }; return }
    val count=wins.groupingBy { it.driver }.eachCount(); val most=count.values.max(); val top=count.filterValues { it==most }.keys
    Column {
        Heading(if(most>1 && top.size<4) "${top.joinToString(" and ")} ${if(top.size>1) "have each won" else "has won"} here ${if(most==2) "twice" else "$most times"}" else "${wins.size} Grands Prix held here")
        T("Pole position won ${wins.count { it.grid==1 }} of ${wins.size} races at this circuit.${if(sealed2026) " The 2026 winner is hidden until you reveal that race." else ""}",color=dim); Spacer(Modifier.height(20.dp))
        val across=if(wide) 4 else 3
        wins.takeLast(16).reversed().chunked(across).forEach { row -> Row(Modifier.padding(bottom=16.dp),horizontalArrangement=Arrangement.spacedBy(26.dp)) {
            row.forEach { w -> Column(Modifier.weight(1f)) { Rule(f1TeamColor(w.team),3.dp); Spacer(Modifier.height(8.dp)); T("${w.year}",25,black); T(w.driver,18,bold); T("${w.teamName}, from ${if(w.grid>0) "P${w.grid}" else "the pit lane"}",14,color=dim) } }
            repeat(across-row.size) { Spacer(Modifier.weight(1f)) }
        } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable private fun LuckPage(data:F1Store,wide:Boolean,inset:Boolean,onSport:(Int)->Unit,onRaces:()->Unit) {
    var limit by remember { mutableIntStateOf(0) }
    var off by remember { mutableStateOf(emptySet<String>()) }
    var picks by remember { mutableStateOf(listOf("NOR","GAS","COL")) }
    var chosen by remember { mutableStateOf<Pair<String,Int>?>(null) }
    val scope=rememberCoroutineScope(); val list=rememberLazyListState()
    val races=remember { grandsPrix.filter { it.season==2026 } }
    fun pick(c:String) { if(c !in picks) picks=(picks+c).takeLast(4) }
    val drivers=remember(limit) { entries26.keys.filter { c -> entries26.getValue(c).second.any { it<=limit } } }
    val lines=remember(limit,off) { drivers.associateWith { data.line(it,limit,off) } }
    val colors=remember(limit) { drivers.associateWith { f1TeamColor(data.team(it,limit.coerceAtLeast(1))) } }
    val marks=remember(limit,off) { drivers.associateWith { c -> (1..limit).filter { r -> data.events(c,r,off).any { it.score!=0 } }.toSet() } }
    LazyColumn(Modifier.fillMaxSize().background(tar),state=list,contentPadding=PaddingValues(bottom=130.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(luckLook.field)) {
                SportBar(0,inset,onSport) { Switch(listOf("Races","Driver luck"),1) { if(it==0) onRaces() } }
                Column(Modifier.padding(horizontal=28.dp,vertical=14.dp)) {
                    T("Driver luck, 2026",40,black)
                    T("${if(limit>0) "Showing everything up to and including ${races[limit-1].track}." else "Tap the last race you’ve watched. Nothing after it will be shown, including in the scale of the chart."} The events come from timing data, race control and race reports. The points are a judgement.",15,modifier=Modifier.padding(vertical=8.dp).widthIn(max=700.dp))
                    races.chunked(if(wide) 23 else 12).forEach { row -> Row(Modifier.padding(top=4.dp),horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                        row.forEach { g -> val lit=g.round<=limit
                            Box(Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(5.dp)).background(if(lit) luckLook.kerb[0] else Color.Black.copy(.3f)).clickable { limit=g.round; chosen=null },contentAlignment=Alignment.Center) { T(shortTrack(g.track),13,bold,if(lit) Color(0xFF2C1026) else paper,lines=1) } }
                        repeat((if(wide) 23 else 12)-row.size) { Spacer(Modifier.weight(1f)) }
                    } }
                }
                Kerb(luckLook.kerb,10.dp)
            }
        }
        if(limit==0) item { Box(Modifier.padding(28.dp)) { Sealed("Luck scores are sealed","A score can give away who retired. Pick how far you’ve watched above, or open the whole season.","I’ve seen all 23 races",luckLook.field,luckLook.kerb) { limit=23 } } }
        else {
            item {
                Column(Modifier.padding(horizontal=28.dp,vertical=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically) { T("Running total by race",26,black,modifier=Modifier.weight(1f)); Btn("Clear picks") { picks=emptyList() }; Btn("Seal again") { limit=0; chosen=null } }
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) { luckKinds.forEach { (k,_) -> val use=k !in off; Btn(if(use) "✓ $k" else k,if(use) paper else tar2,if(use) tar else dim) { off=if(use) off+k else off-k; chosen=null } } }
                    @Composable fun chart(m:Modifier) = LuckChart(lines,colors,picks,limit,marks,chosen,m.height(372.dp)) { c,r -> chosen=c to r; pick(c) }
                    @Composable fun info(m:Modifier) = LuckInfo(data,chosen,off,lines,m)
                    if(wide) Row(horizontalArrangement=Arrangement.spacedBy(24.dp)) { chart(Modifier.weight(1f)); info(Modifier.width(306.dp).heightIn(min=372.dp)) } else { chart(Modifier.fillMaxWidth()); info(Modifier.fillMaxWidth()) }
                    Spacer(Modifier.height(6.dp)); T("Every driver, every race",26,black); T("Tap a name to compare up to four. Tap a score for what happened.",15,color=dim)
                }
            }
            item {
                val across=rememberScrollState()
                BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal=28.dp)) {
                    val cell=((maxWidth-160.dp)/23).coerceAtLeast(38.dp)
                    Column(Modifier.horizontalScroll(across)) {
                        Row { T("Driver",13,color=dim,modifier=Modifier.width(90.dp)); (1..limit).forEach { T("$it",13,color=dim,modifier=Modifier.width(cell),align=TextAlign.Center) }; T("Total",13,color=dim,modifier=Modifier.width(64.dp),align=TextAlign.End) }
                        drivers.sortedByDescending { lines.getValue(it).last() }.forEach { c ->
                            Box(Modifier.width(154.dp+cell*limit)) { Rule(tar3) }
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Box(Modifier.width(90.dp).height(38.dp).clip(RoundedCornerShape(6.dp)).background(if(c in picks) tar3 else Color.Transparent).clickable { if(c in picks) picks=picks-c else pick(c) }.padding(start=6.dp),contentAlignment=Alignment.CenterStart) { CarTag(c,colors.getValue(c)) }
                                (1..limit).forEach { r ->
                                    val e=data.events(c,r,off); val s=e.sumOf { it.score }
                                    Box(Modifier.width(cell).height(38.dp).then(if(e.isEmpty()) Modifier else Modifier.clickable { chosen=c to r; pick(c); scope.launch { list.animateScrollToItem(1) } }).padding(2.dp)
                                        .background(if(e.isEmpty()) Color.Transparent else if(s<=-8) Color(0xFF8E2A20) else if(s<0) Color(0xFF55302B) else if(s>0) Color(0xFF1F5C3A) else tar3,RoundedCornerShape(4.dp))
                                        .then(if(chosen==c to r) Modifier.border(3.dp,Color.White,RoundedCornerShape(4.dp)) else Modifier),contentAlignment=Alignment.Center) { if(e.isNotEmpty()) T(signed(s),14,bold,lines=1) }
                                }
                                T(signed(lines.getValue(c).last()),15,black,modifier=Modifier.width(64.dp),align=TextAlign.End)
                            }
                        }
                    }
                }
            }
            item { Column(Modifier.padding(28.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
                T("An empty cell means none of the checks found anything. They can’t see engine modes, setup trouble, punctures or a yellow flag that spoiled a lap.",15,color=dim)
                FlowFacts(listOf("−10" to "Failure before the start","−9" to "Taken out","−8" to "Mechanical retirement","−5" to "Failure that didn’t end the race","−3" to "Hit by a penalised driver","±1 to 3" to "Safety car or red flag timing","−2" to "Impeded, or lap lost to a red flag","−1 or −2" to "Slow pit stop","0" to "Own fault or unclear","+1" to "Inherited a place","+3" to "Inherited the lead"))
            } }
        }
    }
}
@Composable private fun LuckInfo(data:F1Store,chosen:Pair<String,Int>?,off:Set<String>,lines:Map<String,List<Int>>,modifier:Modifier) {
    val links=LocalUriHandler.current
    Column(modifier.background(tar2,RoundedCornerShape(12.dp)).padding(18.dp)) {
        val events=chosen?.let { data.events(it.first,it.second,off) }.orEmpty()
        val total=chosen?.let { lines[it.first]?.getOrNull(it.second) }
        if(chosen==null || total==null || events.isEmpty()) { T("Tap a point or a score",20,black); T("You’ll see every event behind it, what each one scored, and its source.",color=dim); return@Column }
        T(signed(events.sumOf { it.score }),56,black); T(f1Name(chosen.first),20,bold)
        T("${grandsPrix[chosen.second-1].track}. Running total ${signed(total)}",15,color=dim); Spacer(Modifier.height(10.dp))
        events.forEach { e -> Rule(); Row(Modifier.padding(vertical=8.dp)) { T(signed(e.score),15,black,modifier=Modifier.width(38.dp)); Column {
            T((if(e.session=="Race") "" else e.session+". ")+e.note,14)
            Box(Modifier.heightIn(min=36.dp).clickable { links.openUri(e.url) },contentAlignment=Alignment.CenterStart) { T(if("openf1" in e.url) "OpenF1 data ↗" else if("wikipedia" in e.url) "Race report ↗" else "Formula1.com ↗",14,bold) }
        } } }
        T("Sources can show other results.",13,color=dim)
    }
}
