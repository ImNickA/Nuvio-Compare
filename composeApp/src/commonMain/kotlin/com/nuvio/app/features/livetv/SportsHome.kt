package com.nuvio.app.features.livetv

import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import com.nuvio.app.features.addons.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.json.*
import kotlin.time.Clock
import kotlin.time.Instant

private val fire = Color(0xFFFF513A)
private val ink = Color(0xFF101215)
private val mist = Color(0xFFACB4C0)
private val mint = Color(0xFF83F6C5)
private val corners = RoundedCornerShape(18.dp)
private fun Int.two() = toString().padStart(2,'0')
private fun local(t: Long) = Instant.fromEpochMilliseconds(t).toLocalDateTime(TimeZone.currentSystemDefault())
private fun dateLabel(t: Long) = local(t).let { it.dayOfMonth.two()+" "+it.month.name.take(3) }
private fun timeLabel(t: Long) = local(t).let { it.hour.two()+":"+it.minute.two() }
private fun end(label:String, start:Long) = start + when(label) {
    "Race" -> 120L
    "Sprint qualifying" -> 44L
    else -> 60L
} * 60000L

@Composable private fun Pill(label:String, selected:Boolean=false, click:()->Unit) {
    Text(label, color=if(selected) ink else Color.White, fontSize=14.sp, fontWeight=FontWeight.Bold,
        modifier=Modifier.clip(RoundedCornerShape(50)).background(if(selected) Color.White else Color(0xFF24272C))
            .clickable(onClick=click).padding(horizontal=18.dp,vertical=12.dp))
}
@Composable private fun Strip(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(9.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
private fun TrackMap(track:Circuit, modifier:Modifier) {
    val points = remember(track) { track.coordinates.split(" ").map {
        Offset(it.substringBefore(',').toFloat(),it.substringAfter(',').toFloat())
    } }
    val lap = rememberInfiniteTransition(label="Circuit")
    val progress by lap.animateFloat(0f,1f,infiniteRepeatable(tween(11500,easing=LinearEasing)),label="Lap")
    Canvas(modifier) {
        val w=points.maxOf { it.x }
        val h=points.maxOf { it.y }
        val scale=minOf(size.width/w,size.height/h)*0.87f
        val origin=center-Offset(w,h)*(scale/2f)
        val route=Path()
        points.forEachIndexed { i,p ->
            val q=origin+p*scale
            if(i==0) route.moveTo(q.x,q.y) else route.lineTo(q.x,q.y)
        }
        route.close()
        for (i in 0..18) {
            val x=i*size.width/18
            drawLine(Color.White.copy(alpha=.045f),Offset(x,0f),Offset(x,size.height))
        }
        for (i in 0..10) {
            val y=i*size.height/10
            drawLine(Color.White.copy(alpha=.045f),Offset(0f,y),Offset(size.width,y))
        }
        fun trace(c:Color,dp:Int) = drawPath(route,c,style=Stroke(dp.dp.toPx(),cap=StrokeCap.Round,join=StrokeJoin.Round))
        trace(fire.copy(alpha=.12f),17)
        trace(fire.copy(alpha=.28f),9)
        trace(fire,5)
        trace(Color(0xFFFFD3BD),2)
        val measure=PathMeasure().apply { setPath(route,true) }
        val position=measure.getPosition(measure.length*progress)
        drawCircle(mint.copy(alpha=.2f),12.dp.toPx(),position)
        drawCircle(mint,5.dp.toPx(),position)
        val start=origin+points.first()*scale
        drawCircle(Color.White,6.dp.toPx(),start)
        drawCircle(ink,3.dp.toPx(),start)
    }
}

@Composable private fun Weekend(gp:GP,now:Long) {
    val track=circuits.getValue(gp.track)
    val next=gp.sessions.firstOrNull { end(it.first,it.second)>now }
    val delta=((next?.second ?: now)-now)/60000
    val flag=when {
        next==null -> "WEEKEND COMPLETE"
        now>=next.second -> next.first.uppercase()+"   •   SCHEDULED NOW"
        else -> next.first.uppercase()+"   /   "+(delta/1440)+"D "+(delta/60%24)+"H "+(delta%60)+"M"
    }
    BoxWithConstraints(Modifier.fillMaxWidth().clip(corners).background(Brush.linearGradient(listOf(Color(0xFF20262F),ink,Color(0xFF441B19)))).padding(22.dp)) {
        val wide=maxWidth>560.dp
        Column {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("ROUND "+gp.round.two()+"    /    "+gp.season, color=fire,fontWeight=FontWeight.Black,letterSpacing=2.sp,fontSize=13.sp)
                    Text(gp.title+" Grand Prix",color=Color.White,fontWeight=FontWeight.Black,fontSize=if(wide) 38.sp else 29.sp,lineHeight=42.sp)
                    Text(track.name,color=mist,fontSize=16.sp)
                    Text(gp.track+"   ·   "+track.metres+" m",color=mist,fontSize=14.sp)
                    Spacer(Modifier.height(4.dp))
                    Text(flag,color=mint,fontSize=13.sp,fontWeight=FontWeight.Bold)
                }
                if(wide) TrackMap(track,Modifier.weight(1f).height(216.dp))
            }
            if(!wide) TrackMap(track,Modifier.fillMaxWidth().height(170.dp))
        }
    }
}

private data class Listing(val addon:ManagedAddon,val id:String,val type:String,val title:String)
private fun JsonObject.str(k:String)=(get(k) as? JsonPrimitive)?.contentOrNull.orEmpty()
private suspend fun resources(addon:ManagedAddon,resource:String,type:String,id:String,extra:String?=null):List<JsonObject> {
    val uri=buildAddonResourceUrl(addon.manifestUrl,resource,type,id,extra)
    val body=fetchAddonResponseText(uri,true)
    val key=if(resource=="catalog") "metas" else "streams"
    return (Json.parseToJsonElement(body).jsonObject[key] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
}

private suspend fun resolve(item:Listing): List<LiveTvChannel> =
    resources(item.addon,"stream",item.type,item.id).mapIndexedNotNull { index,stream ->
        val url=stream.str("url")
        if(!url.startsWith("https://") || stream.containsKey("infoHash") || stream["behaviorHints"]?.toString()?.contains("proxyHeaders")==true) return@mapIndexedNotNull null
        LiveTvChannel("sports-${item.id}-$index",item.title+" · "+(index+1),url)
    }.distinctBy { it.streamUrl }

internal expect suspend fun testSport(url:String): Boolean

private suspend fun fastest(options:List<LiveTvChannel>): LiveTvChannel? = coroutineScope {
    val candidates=options.filter { it.streamUrl.startsWith("https://") && it.headers.isEmpty() && it.drm==null }
        .distinctBy { it.streamUrl }.take(9)
    val results=kotlinx.coroutines.channels.Channel<LiveTvChannel?>(kotlinx.coroutines.channels.Channel.UNLIMITED)
    val jobs=mutableListOf<Job>()
    val queue=candidates.iterator()
    fun start() {
        if(!queue.hasNext()) return
        val channel=queue.next()
        jobs+=launch {
            val ok=withTimeoutOrNull(11500L) { testSport(channel.streamUrl) }==true
            results.send(if(ok) channel else null)
        }
    }
    repeat(3) { start() }
    try {
        repeat(candidates.size) {
            val winner=results.receive()
            if(winner!=null) return@coroutineScope winner
            start()
        }
        null
    } finally { jobs.forEach { it.cancel() } }
}

@Composable internal fun SportsHome(
    scroll:Flow<Unit>, onChannel:(LiveTvChannel)->Unit, onVod:(LiveTvVodPlayback)->Unit
) {
    val ui by remember { LiveTvRepository.ensureChannelsLoaded(); LiveTvRepository.uiState }.collectAsState()
    val addons by AddonRepository.uiState.collectAsState()
    val f1=addons.addons.enabledAddons().firstOrNull { it.manifest?.id=="community.f1live" }
    val links=LocalUriHandler.current
    var tab by rememberSaveable { mutableStateOf(0) }
    var now by remember { mutableStateOf(Clock.System.now().toEpochMilliseconds()) }
    var index by rememberSaveable { mutableStateOf(grandsPrix.indexOfFirst { end("Race",it.start)>now }.let { if(it<0) grandsPrix.lastIndex else it }) }
    val gp=grandsPrix[index]
    val list=rememberLazyListState()
    val calendar=rememberLazyListState()
    val scope=rememberCoroutineScope()
    var playback by remember { mutableStateOf<Job?>(null) }
    var message by remember { mutableStateOf("") }
    var picks by remember { mutableStateOf(emptyList<LiveTvChannel>()) }
    var isReplay by remember { mutableStateOf(false) }
    var activeTest by remember { mutableStateOf(false) }
    var generation by remember { mutableStateOf(0) }
    fun clear() {
        generation++
        playback?.cancel()
        activeTest=false
        message=""
        picks=emptyList()
    }
    fun play(channel:LiveTvChannel,replay:Boolean) {
        if(replay) onVod(LiveTvVodPlayback(channel.id,channel.name,channel.streamUrl,channel.headers,channel.streamType,null))
        else onChannel(channel)
    }
    fun check(replay:Boolean, sources:suspend ()->List<LiveTvChannel>) {
        clear()
        val token=generation
        isReplay=replay
        activeTest=true
        message="Looking for streams…"
        playback=scope.launch {
            try {
                val options=withTimeoutOrNull(16000L) { sources() }.orEmpty()
                if(token!=generation) return@launch
                picks=options
                message="Testing video startup…"
                val first=fastest(options)
                if(token!=generation) return@launch
                message=when {
                    options.isEmpty() -> "No direct links returned. Try another channel or the guide."
                    first==null -> "Couldn’t confirm playback. Choose a source manually."
                    else -> "First ready · "+first.name
                }
                if(first!=null) play(first,replay)
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { if(token==generation) message="Source unavailable. Try another channel." }
            finally { if(token==generation) activeTest=false }
        }
    }
    LaunchedEffect(Unit) { while(true) { now=Clock.System.now().toEpochMilliseconds(); delay(30000L) } }
    LaunchedEffect(scroll) { scroll.collect { tab=0; clear(); list.scrollToItem(0) } }
    LaunchedEffect(index,tab) { if(tab==0) calendar.scrollToItem((index-1).coerceAtLeast(0)) }
    var live by remember { mutableStateOf(emptyList<Listing>()) }
    var archives by remember { mutableStateOf(emptyList<Listing>()) }
    var refresh by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(false) }
    LaunchedEffect(f1,refresh) {
        live=emptyList()
        archives=emptyList()
        loading=false
        if(f1==null) return@LaunchedEffect
        loading=true
        suspend fun catalog(type:String,id:String,extra:String?=null):List<Listing> = try {
            withTimeoutOrNull(15000L) {
                resources(f1,"catalog",type,id,extra).mapNotNull {
                    val key=it.str("id")
                    if(key.isBlank()) null else Listing(f1,key,type,it.str("name"))
                }
            }.orEmpty()
        } catch(e:CancellationException) { throw e } catch(_:Exception) { emptyList() }
        val history=async { catalog("movie","replays","genre=Formula%201") }
        live=catalog("tv","f1-channels").sortedByDescending { it.title.contains("sky",true) }
        archives=history.await()
        loading=false
    }
    val sportChannels=remember(tab,ui.channels,ui.favoriteChannelIds) {
        val pattern=if(tab==0) Regex("formula[ ._-]?(1|one)|\\bf1\\b|motorsport|motors tv",RegexOption.IGNORE_CASE)
            else Regex("football|soccer|uefa|euro |bbc one|itv1|sky sports|tnt sports|bein sport",RegexOption.IGNORE_CASE)
        ui.channels.filter { pattern.containsMatchIn(it.name) }.sortedByDescending { (if(it.id in ui.favoriteChannelIds) 4 else 0)+(if(it.name.contains("Sky",true)) 2 else 0) }
    }
    Column(Modifier.fillMaxSize().background(Color(0xFF090B0E)).statusBarsPadding().padding(horizontal=18.dp)) {
        Spacer(Modifier.height(10.dp))
        Strip {
            Text("Sports",fontSize=24.sp,fontWeight=FontWeight.Black,color=Color.White,modifier=Modifier.padding(end=10.dp))
            listOf("Formula 1","Football","Channels & guide","Driver luck").forEachIndexed { i,name ->
                Pill(name,tab==i) { clear(); tab=i; scope.launch { list.scrollToItem(0) } }
            }
        }
        Spacer(Modifier.height(12.dp))
        if(tab==2) {
            LiveTvScreen(Modifier.weight(1f),scroll,onChannel,onVod)
        } else if(tab==3) DriverLuck() else LazyColumn(Modifier.weight(1f),state=list,verticalArrangement=Arrangement.spacedBy(13.dp),contentPadding=PaddingValues(bottom=130.dp)) {
            if(tab==0) {
                item { Weekend(gp,now) }
                item {
                    LazyRow(state=calendar,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        itemsIndexed(grandsPrix) { i,race ->
                            Column(Modifier.clip(RoundedCornerShape(12.dp)).background(if(i==index) fire else ink).clickable { clear(); index=i }.padding(13.dp)) {
                                Text("${race.season}   /   R${race.round.two()}",fontSize=11.sp,color=Color.White)
                                Text(race.track,fontWeight=FontWeight.Bold,color=Color.White)
                                Text(dateLabel(race.start),fontSize=12.sp,color=Color.White)
                            }
                        }
                    }
                }
                item {
                    Column(Modifier.fillMaxWidth().clip(corners).background(ink).padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                        Text("WEEKEND     /     LOCAL TIME     •     NO RESULTS",color=mist,fontWeight=FontWeight.Bold,fontSize=12.sp)
                        gp.sessions.forEach { (name,start) ->
                            val past=now>=end(name,start)
                            val current=!past && now>=start
                            val tone=if(current) mint else if(past) mist else Color.White
                            val page=if(gp.season==2026 && past) archive2026[gp.round to name] else null
                            Row(Modifier.fillMaxWidth().clickable(enabled=page!=null) {
                                if(page!=null) links.openUri("https://fullraces.com/"+page)
                            }.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(name,Modifier.weight(1f),color=tone,fontWeight=FontWeight.Bold,fontSize=14.sp)
                                Text(dateLabel(start)+"   "+timeLabel(start),color=tone,fontSize=13.sp)
                                Text(if(page!=null) "Replay ↗" else if(past) "Passed" else if(current) "Now*" else "Next up".takeIf { gp.sessions.firstOrNull { end(it.first,it.second)>now }?.first==name } ?: "Upcoming",
                                     Modifier.width(88.dp),textAlign=androidx.compose.ui.text.style.TextAlign.End,color=tone,fontSize=12.sp)
                            }
                        }
                        Text("Scheduled times only. Replay links open FullRaces and may contain spoilers.",color=mist,fontSize=11.sp)
                    }
                }
                item {
                    Strip {
                        Pill("Last race") {
                            clear()
                            index=grandsPrix.indexOfLast { end("Race",it.start)<=now }.coerceAtLeast(0)
                        }
                        Pill("Next weekend") {
                            clear()
                            index=grandsPrix.indexOfFirst { end("Race",it.start)>now }.let { if(it<0) grandsPrix.lastIndex else it }
                        }
                        Pill("FullRaces ↗") { links.openUri("https://fullraces.com/f1-race-replays") }
                        Pill("F1 TV ↗") { links.openUri("https://f1tv.formula1.com/") }
                        Pill("Channel 4 ↗") { links.openUri("https://www.channel4.com/programmes/formula-1") }
                    }
                }
                val matches=archives.filter {
                    it.title.contains(gp.season.toString()) && (it.title.contains(gp.title,true) || it.title.contains(gp.track,true))
                }
                if(matches.isNotEmpty()) item {
                    Text("Weekend replays",color=Color.White,fontWeight=FontWeight.Bold,fontSize=20.sp)
                    Strip {
                        matches.forEachIndexed { n,it ->
                            val type=when {
                                it.title.contains("qual",true) -> "Qualifying"
                                it.title.contains("sprint",true) -> "Sprint"
                                it.title.contains("practice",true) -> "Practice"
                                else -> "Replay"
                            }
                            val label="$type ${n+1}"
                            Pill(label) { check(true) { resolve(it.copy(title=gp.track+" · "+label)) } }
                        }
                    }
                }
            } else {
                item {
                    Text("International football",fontSize=26.sp,fontWeight=FontWeight.Black,color=Color.White)
                    Text("UK coverage and live channels",color=mist)
                    Spacer(Modifier.height(14.dp))
                    Strip {
                        Pill("BBC iPlayer ↗") { links.openUri("https://www.bbc.co.uk/iplayer") }
                        Pill("ITVX ↗") { links.openUri("https://www.itv.com/watch") }
                        Pill("UEFA.tv ↗") { links.openUri("https://www.uefa.tv/") }
                    }
                }
            }
            item {
                Text(if(tab==0) "Live channels  ·  Now" else "Football channels",fontWeight=FontWeight.Black,color=Color.White,fontSize=22.sp)
                Text("Live TV is separate from the selected weekend. External pages may show results.",color=mist,fontSize=12.sp)
                Spacer(Modifier.height(8.dp))
                Strip {
                    if(tab==0) {
                        if(f1==null) Pill("Set up F1 Live ↗") { links.openUri("https://stremio-addons.net/addons/f1-live") }
                        else Pill(if(loading) "Checking F1 Live…" else "Refresh F1 Live") { refresh++ }
                    }
                    val directory="https://iptv-org.github.io/iptv/categories/sports.m3u"
                    if(ui.playlists.none { it.source==directory }) Pill("Add IPTV-org sports") { LiveTvRepository.addPlaylistUrl("IPTV-org Sports",directory) }
                    Pill("All channels") { clear(); tab=2 }
                }
                Text("IPTV-org is an optional third-party directory. Availability varies by country and it does not guarantee F1 coverage.",fontSize=12.sp,color=mist)
            }
            if(activeTest || message.isNotBlank()) item {
                Column(Modifier.fillMaxWidth().clip(corners).background(ink).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(message,color=mint)
                    Strip {
                        Pill(if(activeTest) "Cancel" else "Clear") { clear() }
                        picks.forEachIndexed { n,channel -> Pill("Source ${n+1}") { val replay=isReplay; clear(); play(channel,replay) } }
                    }
                }
            }
            if(tab==0) {
                if(f1!=null && !loading && live.isEmpty()) item { Text("F1 Live returned no channels. Check its configuration or try on a race weekend.",color=mist) }
                itemsIndexed(live) { n,item ->
                    val safe=when {
                        item.title.contains("sky",true) -> "Sky Sports F1"
                        item.title.contains("f1 tv",true) -> "F1 TV"
                        else -> "F1 Live"
                    }+" · ${n+1}"
                    SportRow(safe,"Check sources & play") { check(false) { resolve(item.copy(title=safe)) } }
                }
            }
            if(sportChannels.isEmpty()) item { Text(if(ui.isLoading) "Loading playlists…" else "No matching playlist channels. Add a playlist in Live TV settings or open the guide.",color=mist) }
            val sky=sportChannels.filter { it.name.contains("sky",true) && it.name.contains("f1",true) }
            if(tab==0 && sky.size>1) item { Strip { Pill("Play fastest Sky F1 feed",true) { check(false) { sky } } } }
            items(sportChannels) { channel ->
                SportRow(channel.name,channel.playlistName ?: "Live TV") { clear(); onChannel(channel) }
            }
        }
    }
}

@Composable private fun SportRow(name:String,detail:String,onPlay:()->Unit) {
    Row(Modifier.fillMaxWidth().clip(corners).background(ink).clickable(onClick=onPlay).padding(17.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name,color=Color.White,fontWeight=FontWeight.Bold,maxLines=1,overflow=TextOverflow.Ellipsis)
            Text(detail,color=mist,fontSize=13.sp)
        }
        Text("Play  ▶",color=mint,fontWeight=FontWeight.Bold)
    }
}

private fun Int.signed()=if(this>0) "+$this" else toString()

@Composable private fun DriverLuck() {
    val links=LocalUriHandler.current
    var revealed by remember { mutableStateOf(false) }
    var limit by remember { mutableIntStateOf(1) }
    var code by remember { mutableStateOf("NOR") }
    val races=remember { grandsPrix.filter { it.season==2026 } }
    LazyColumn(Modifier.fillMaxSize(),contentPadding=PaddingValues(bottom=130.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item {
            Text("2026   /   DRIVER LUCK",color=mint,fontWeight=FontWeight.Bold,letterSpacing=2.sp)
            Text("How far have you watched?",color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Black)
            Text("Reveals incidents through the selected Grand Prix, including the race. External links may reveal later results.",color=mist)
        }
        item {
            Strip {
                races.forEach { gp -> Pill("R${gp.round.two()}  ${gp.track}",limit==gp.round) {
                    limit=gp.round
                    revealed=false
                } }
            }
        }
        item {
            Pill(if(revealed) "Hide incidents" else "Reveal through "+races[limit-1].track,true) { revealed=!revealed }
        }
        if(revealed) {
            item {
                Strip {
                    entries26.keys.forEach { key -> Pill(key,code==key) { code=key } }
                }
            }
            val line=luckLine(code,limit)
            val driver=entries26.getValue(code)
            item(key=code+"-"+limit) {
                var selected by remember { mutableIntStateOf(line.indexOfLast { it.events.isNotEmpty() }.let { if(it<0) line.lastIndex else it }) }
                val focus=line[selected]
                val span=maxOf(10,line.maxOf { kotlin.math.abs(it.total) })
                Column(Modifier.fillMaxWidth().clip(corners).background(ink).padding(18.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text(driver.first,color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Black)
                    Text("CUMULATIVE   /   ${line.last().total.signed()}   ·   ${line.sumOf { it.events.size }} documented events",color=mist)
                    Box(Modifier.fillMaxWidth().height(190.dp)) {
                        Canvas(Modifier.fillMaxSize().padding(horizontal=10.dp,vertical=12.dp)
                            .pointerInput(code,limit) {
                                detectTapGestures { pos -> selected=((pos.x/size.width*line.size+0.5f).toInt()-1).coerceIn(line.indices) }
                            }) {
                            fun dot(i:Int,value:Int)=Offset((i+1)*size.width/line.size,center.y*(1f-value.toFloat()/span))
                            for(j in 0..4) {
                                val y=size.height*j/4
                                drawLine(Color.White.copy(alpha=if(j==2) .35f else .08f),Offset(0f,y),Offset(size.width,y))
                            }
                            var prior=dot(-1,0)
                            line.forEachIndexed { i,point ->
                                val at=dot(i,point.total)
                                val tint=when {
                                    at.y<prior.y -> mint
                                    at.y>prior.y -> fire
                                    else -> mist
                                }
                                drawLine(tint,prior,at,3.dp.toPx(),StrokeCap.Round)
                                if(point.events.isNotEmpty()) drawCircle(tint,5.dp.toPx(),at)
                                if(i==selected) {
                                    drawLine(Color.White.copy(alpha=.4f),Offset(at.x,0f),Offset(at.x,size.height))
                                    drawCircle(Color.White,8.dp.toPx(),at,style=Stroke(2.dp.toPx()))
                                }
                                prior=at
                            }
                        }
                        Text("+$span",Modifier.align(Alignment.TopStart),color=mint,fontSize=11.sp)
                        Text("−$span",Modifier.align(Alignment.BottomStart),color=fire,fontSize=11.sp)
                    }
                    Text("R01   /   Tap a point to inspect a session   /   R${limit.two()}",color=mist,fontSize=12.sp)
                    Strip {
                        Pill("‹ Previous") { selected=(selected-1).coerceAtLeast(0) }
                        Pill("Next ›") { selected=(selected+1).coerceAtMost(line.lastIndex) }
                    }
                    Text("${focus.gp.track}   ·   ${focus.label}   /   Total ${focus.total.signed()}",color=Color.White,fontWeight=FontWeight.Bold)
                    if(focus.events.isEmpty()) Text(if(focus.gp.round !in driver.second) "No race entry recorded." else "No scored incident in this sample.",color=mist)
                    focus.events.forEach { e ->
                        Text(e.score.signed()+"   "+e.note,color=if(e.score<0) fire else mint)
                        Pill("Evidence ↗") { links.openUri(e.url) }
                    }
                    Strip {
                        line.forEachIndexed { i,p ->
                            if(p.events.isNotEmpty()) Pill(p.gp.track+" "+p.events.sumOf { it.score }.signed(),i==selected) { selected=i }
                        }
                    }
                }
            }
            item {
                Text("How the score works",fontWeight=FontWeight.Bold,color=Color.White)
                Text("Selected 2026 incidents only. Each step is qualifying, sprint qualifying, sprint or race. A flat line can mean missing evidence. Scores are estimates, not official standings. No automatic updates.",color=mist)
                Text("−10 technical DNS   ·   −9 taken out   ·   −8 mechanical retirement   ·   −5 no qualifying time due to failure   ·   −3 contact caused by another driver   ·   −2 impeded   ·   0 own error   ·   +1 inherited place   ·   +3 inherited lead",color=mist)
                Text("Sources include Formula 1 reports, OpenF1 timing and race control, and Jolpica race entries.",color=mist)
            }
        }
    }
}
