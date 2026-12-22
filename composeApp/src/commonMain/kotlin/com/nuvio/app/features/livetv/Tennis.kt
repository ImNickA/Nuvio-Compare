package com.nuvio.app.features.livetv

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlin.math.*
import kotlin.time.Instant

/** Court, surround and ball-mark colours. A design choice based on each surface. */
internal class Surface(court:Long,around:Long,mark:Long,val label:String) { val court=Color(court); val around=Color(around); val mark=Color(mark) }
private val clay=Surface(0xFFC65A2E,0xFF9A3D1C,0xFFF0B48C,"Clay")
private val grass=Surface(0xFF4C8B3B,0xFF22532B,0xFFD9E8A8,"Grass")
private val indoor=Surface(0xFF3D55B8,0xFF1C2154,0xFFBFD0FF,"Indoor hard court")
private val hard=Surface(0xFF2B6CB8,0xFF134478,0xFFCFE6FF,"Hard court")
internal fun Tour.look()=when {
    place=="Australian Open"->Surface(0xFF2196D3,0xFF0B5E92,0xFFD8F2FF,"Hard court")
    place=="US Open"->Surface(0xFF2F62AE,0xFF2A613D,0xFFCFE6FF,"Hard court")
    place=="Indian Wells"->Surface(0xFF6A4299,0xFF2C6B47,0xFFE7D4FF,"Hard court")
    place=="Wimbledon"->Surface(0xFF5B9A3F,0xFF1D4A2A,0xFFE6EDB0,"Grass")
    surface=="c"->clay; surface=="g"->grass; surface=="i"->indoor; surface=="h"->hard; else->Surface(0xFF2F7C86,0xFF17474F,0xFFD2F2F5,"") }
private fun Tour.from()=Instant.parse(start+"T00:00:00Z").toEpochMilliseconds()
private fun Tour.until()=Instant.parse(end+"T05:00:00Z").toEpochMilliseconds()
private const val dayLong=86400000L

private val roundOrder=listOf("Qualifying 1st Round","Qualifying 2nd Round","Qualifying Final","Group Stage","Round 1","Round 2","Round 3","Round 4","Quarterfinal","Semifinal","Final")
private fun roundName(r:String)=when(r) { "Quarterfinal"->"Quarter-finals"; "Semifinal"->"Semi-finals"; "Qualifying 1st Round"->"Qualifying, round 1"; "Qualifying 2nd Round"->"Qualifying, round 2"; "Qualifying Final"->"Qualifying, last round"; "Group Stage"->"Group stage"; else->r }
private fun place(r:String)=roundOrder.indexOf(r).let { if(it<0) 7 else it }
/** Names in later rounds say who won earlier ones. */
private fun freeNames(r:String)=r in setOf("Qualifying 1st Round","Group Stage","Round 1","")

@Composable internal fun TennisHome(now:Long,onSport:(Int)->Unit,onWatch:()->Unit,scroll:Flow<Unit>,extras:@Composable ()->Unit={}) {
    var men by rememberSaveable { mutableStateOf(true) }
    var doubles by rememberSaveable { mutableStateOf(false) }
    val tours=remember(men) { tennisCalendar.filter { if(men) it.men else it.women } }
    var id by rememberSaveable { mutableStateOf<String?>(null) }
    val tour=tours.firstOrNull { it.id==id } ?: tours.filter { it.until()>now && it.from()<=now }.let { on -> on.firstOrNull { it.major } ?: on.firstOrNull() } ?: tours.firstOrNull { it.from()>now } ?: tours.last()
    var tab by rememberSaveable { mutableStateOf("Matches") }
    val open=remember { mutableStateListOf<String>() }
    var games by remember { mutableStateOf<Pair<String,List<Rubber>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val clock by rememberUpdatedState(now)
    val list=rememberLazyListState(); val scope=rememberCoroutineScope()
    val key="${tour.id}-$men"
    LaunchedEffect(key,retry) {
        failed=false
        while(true) {
            val day=clock.coerceIn(tour.from()+dayLong,max(tour.from()+dayLong,tour.until()-2*dayLong))
            try { games=key to tennisMatches(tour,men,day); failed=false } catch(e:CancellationException) { throw e } catch(_:Exception) { failed=games?.first!=key }
            if(clock !in tour.from()..tour.until()) break
            delay(60000L)
        }
    }
    LaunchedEffect(scroll) { scroll.collect { list.animateScrollToItem(0) } }
    val ready=games?.takeIf { it.first==key }?.second
    val slug=(if(men) "mens" else "womens")+if(doubles) "-doubles" else "-singles"
    val matches=ready.orEmpty().filter { it.kind==slug }.let { m -> if(m.all { it.a.name==undecided && it.b.name==undecided }) emptyList() else m }
    val live=ready.orEmpty().filter { it.state==When.Live }
    val look=tour.look()
    fun nameKey(r:String)="$key-$slug-$r"
    fun named(m:Rubber)=freeNames(m.round) || nameKey(m.round) in open
    Column(Modifier.fillMaxSize().background(tar)) {
        if(live.isNotEmpty()) LiveBanner("${if(live.size==1) "Live tennis" else "${live.size} matches on court"} ${if(tour.place.endsWith("Open")) "at the" else if(tour.major || tour.place.endsWith("Club")) "at" else "in"} ${tour.place}",
            live.map { it.court }.filter { it.isNotBlank() }.distinct().take(3).joinToString(", ").ifBlank { "On court now" },true,onWatch)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide=maxWidth>820.dp
            LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=130.dp)) {
                item { Column(Modifier.fillMaxWidth().background(look.around)) {
                    SportBar(2,live.isEmpty(),onSport) { Switch(listOf("Men","Women"),if(men) 0 else 1) { men=it==0 } }
                    @Composable fun words(m:Modifier) = Column(m) {
                        T(tour.place,if(tour.major) 58 else 50,black)
                        Spacer(Modifier.height(8.dp)); if(tour.name!=tour.place) T(tour.name,16,FontWeight.Medium,lines=2)
                        T(listOf("${shortDay(tour.from()+dayLong/2)} to ${shortDay(tour.until()-dayLong/2)} ${tour.end.take(4)}",look.label.lowercase()).filter { it.isNotBlank() }.joinToString(", "),16,FontWeight.Medium)
                        Spacer(if(wide) Modifier.weight(1f) else Modifier.height(22.dp))
                        val wait=(tour.from()-now)/dayLong
                        val on=now in tour.from()..tour.until()
                        T(when { live.isNotEmpty()->"${live.size} on court now"; on->"On now"; wait>1->"$wait days to go"; wait>=0->"Starts within a day"; else->"Finished" },31,black)
                        T(when { on || wait>=0->if(matches.isEmpty()) (if(ready==null && !failed) "Loading matches…" else if(on) "No matches in the feed right now." else "The draw isn’t out yet.") else matches.count { it.state==When.Next }.let { if(it==0) "No more matches scheduled yet." else "$it ${if(doubles) "doubles" else "singles"} match${if(it==1) "" else "es"} to come." }; else->"Results stay sealed until you open them." })
                        if(on) { Spacer(Modifier.height(14.dp)); Btn("Find a channel",Color.White,tar,tall=true,click=onWatch) }
                        Spacer(Modifier.height(18.dp))
                    }
                    if(wide) Row(Modifier.fillMaxWidth().height(400.dp)) { words(Modifier.width(400.dp).fillMaxHeight().padding(start=28.dp,top=18.dp)); Court(look,Modifier.weight(1f).fillMaxHeight()) }
                    else { words(Modifier.padding(horizontal=28.dp,vertical=16.dp)); Court(look,Modifier.fillMaxWidth().height(330.dp)) }
                    Box(Modifier.fillMaxWidth().height(5.dp).background(Color.White))
                } }
                item { Season(tours,tour,now) { id=it } }
                stickyHeader { Tabs(listOf("Matches","Draw","Rankings","Where to watch"),tab,{ Box(Modifier.fillMaxSize().background(Color(0xFFDDF24B))) }) { tab=it } }
                when(tab) {
                    "Matches" -> {
                        item { Row(Modifier.padding(horizontal=28.dp,vertical=16.dp),verticalAlignment=Alignment.CenterVertically) {
                            Switch(listOf("Singles","Doubles"),if(doubles) 1 else 0) { doubles=it==1 }; Spacer(Modifier.weight(1f))
                            if(matches.isNotEmpty()) { val rounds=matches.map { nameKey(it.round) }.distinct(); val every=rounds.all { it in open }
                                Btn(if(every) "Seal everything" else "I’ve seen it all") { if(every) { open-=rounds.toSet(); open-=matches.map { it.id }.toSet() } else { open+=rounds.filter { it !in open }; open+=matches.map { it.id }.filter { it !in open } } } }
                        } }
                        if(matches.isEmpty()) item { Column(Modifier.padding(horizontal=28.dp)) {
                            if(failed) { Note("Matches didn’t load","The score service didn’t answer. Your channels still work."); Btn("Try again") { retry++ } }
                            else if(ready==null) Note("Loading matches…","") else Note("No ${if(doubles) "doubles" else "singles"} matches yet",if(tour.from()>now) "They’ll appear here when the draw is made." else "The feed has none for this event.")
                        } }
                        matches.groupBy { it.round }.entries.sortedWith(compareByDescending<Map.Entry<String,List<Rubber>>> { e -> e.value.any { it.state==When.Live } }.thenBy { place(it.key).let { p -> if(p<3) p+20 else p } }).forEach { (round,group) ->
                            item(key="r$round") { Row(Modifier.fillMaxWidth().padding(start=28.dp,end=28.dp,top=20.dp,bottom=10.dp),verticalAlignment=Alignment.CenterVertically) {
                                T(roundName(round),24,black,modifier=Modifier.weight(1f)); T(if(group.any { it.state==When.Live }) "On now" else if(group.all { it.state==When.Past }) "Finished" else shortDay(group.first { it.state!=When.Past }.start),15,color=dim)
                            } }
                            if(!freeNames(round) && nameKey(round) !in open) item(key="g$round") { Box(Modifier.padding(horizontal=28.dp)) {
                                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tar2).padding(16.dp),verticalAlignment=Alignment.CenterVertically) { T("${group.size} match${if(group.size>1) "es" else ""}. The names give away earlier results.",15,color=dim,modifier=Modifier.weight(1f)); Btn("Show who’s playing",look.around,Color.White) { open+=nameKey(round) } }
                            } }
                            else group.sortedBy { when(it.state) { When.Live->0; When.Next->1; else->2 } }.chunked(if(wide) 3 else 2).forEach { row -> item(key=row[0].id) {
                                Row(Modifier.padding(horizontal=28.dp,vertical=6.dp).height(IntrinsicSize.Min),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    row.forEach { m -> Scoreboard(m,look,m.id in open,Modifier.weight(1f).fillMaxHeight()) { if(m.id in open) open-=m.id else open+=m.id } }
                                    repeat((if(wide) 3 else 2)-row.size) { Spacer(Modifier.weight(1f)) }
                                } } }
                        }
                    }
                    "Draw" -> item { Box(Modifier.padding(28.dp)) {
                        val main=matches.filter { place(it.round) in 4..10 }
                        if(main.isEmpty()) Note("The draw isn’t out yet","The last rounds will appear here as a bracket.")
                        else if("draw-$key-$slug" in open) Bracket(main,look,wide) { open-="draw-$key-$slug" }
                        else Cover("The draw is sealed","It shows who won every match in the last rounds.","Open the draw",look.around) { open+="draw-$key-$slug" }
                    } }
                    "Rankings" -> item { Box(Modifier.padding(28.dp)) {
                        if("rank-$men" in open) Rankings(men,look) { open-="rank-$men" } else Cover("Rankings are sealed","They move after every tournament, so they can hint at who won.","Show the rankings",look.around) { open+="rank-$men" }
                    } }
                    else -> item { Box(Modifier.padding(28.dp)) { extras() } }
                }
            }
        }
    }
}

@Composable private fun Season(tours:List<Tour>,chosen:Tour,now:Long,pick:(String)->Unit) {
    val strip=rememberLazyListState((tours.indexOf(chosen)-1).coerceAtLeast(0))
    LaunchedEffect(tours) { strip.scrollToItem((tours.indexOf(chosen)-1).coerceAtLeast(0)) }
    LazyRow(Modifier.fillMaxWidth(),state=strip,contentPadding=PaddingValues(horizontal=26.dp,vertical=10.dp),verticalAlignment=Alignment.CenterVertically) {
        itemsIndexed(tours) { i,t ->
            if(i==0 || tours[i-1].end.take(4)!=t.end.take(4)) T(t.end.take(4),26,black,modifier=Modifier.padding(horizontal=10.dp))
            val look=t.look(); val on=t===chosen
            Column(Modifier.width(if(t.major) 132.dp else 104.dp).clip(RoundedCornerShape(8.dp)).background(if(on) tar3 else Color.Transparent).clickable { pick(t.id) }.padding(6.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                Canvas(Modifier.size(if(t.major) 78.dp else 58.dp,38.dp)) {
                    drawRoundRect(look.around,cornerRadius=CornerRadius(4.dp.toPx()))
                    val p=6.dp.toPx(); val r=Rect(p*1.3f,p,size.width-p*1.3f,size.height-p); val s=Stroke(1.2.dp.toPx())
                    drawRect(look.court,r.topLeft,r.size); drawRect(Color.White,r.topLeft,r.size,style=s)
                    val a=r.height*.13f; drawLine(Color.White,Offset(r.left,r.top+a),Offset(r.right,r.top+a),s.width); drawLine(Color.White,Offset(r.left,r.bottom-a),Offset(r.right,r.bottom-a),s.width)
                    val b=r.width*.23f; drawLine(Color.White,Offset(r.left+b,r.top+a),Offset(r.left+b,r.bottom-a),s.width); drawLine(Color.White,Offset(r.right-b,r.top+a),Offset(r.right-b,r.bottom-a),s.width)
                    drawLine(Color.White,Offset(r.left+b,center.y),Offset(r.right-b,center.y),s.width); drawLine(Color.White,Offset(center.x,0f+p/2),Offset(center.x,size.height-p/2),2.dp.toPx())
                }
                Spacer(Modifier.height(4.dp)); T(t.place,13,if(t.major) black else bold,lines=1)
                T(if(now in t.from()..t.until()) "On now" else shortDay(t.from()+dayLong/2),13,color=if(on) Color.White else dim,lines=1)
            }
        }
    }
}

// Court in metres: x across, y from the near baseline to the far one, z up. The camera sits high behind the near baseline.
private const val W=5.485f
private const val L=23.77f
private class V(val x:Float,val y:Float,val z:Float=0f)
private fun look(p:V):Offset {
    val cy=-10.5f; val cz=8.2f; val ty=9f
    val len=sqrt((ty-cy)*(ty-cy)+cz*cz); val fy=(ty-cy)/len; val fz=-cz/len
    val ry=p.y-cy; val rz=p.z-cz
    val depth=ry*fy+rz*fz
    return Offset(p.x/depth,-(ry*-fz+rz*fy)/depth)
}
private val hits=listOf(-2.2f,3.1f,-3.4f,1.2f,3.6f,-1.4f,-3.0f,2.4f)
private val deep=listOf(20.5f,3.6f,21.8f,2.4f,19.6f,4.4f,22f,3f)
private const val shot=1.35f
private const val bounce=.68f
private fun ball(t:Float):V {
    val i=(t/shot).toInt(); val u=t/shot-i
    val near=i%2==0
    val x0=hits[i%8]; val x1=hits[(i+1)%8]; val y0=if(near) -.6f else L+.6f; val y1=if(near) L+.6f else -.6f; val yb=deep[i%8]
    return if(u<bounce) { val v=u/bounce; V(x0+(x1-x0)*u,y0+(yb-y0)*v,(1-v)+6.2f*v*(1-v)) } else { val v=(u-bounce)/(1-bounce); V(x0+(x1-x0)*u,yb+(y1-yb)*v,v+1.4f*v*(1-v)) }
}

/** A looping rally. It is decoration, not a real point. */
@Composable internal fun Court(look:Surface,modifier:Modifier) {
    val time=remember { mutableFloatStateOf(5.2f) }
    LaunchedEffect(Unit) { var last=withFrameNanos { it }; while(true) withFrameNanos { t -> time.floatValue=(time.floatValue+min(.05f,(t-last)/1e9f))%(shot*8*100); last=t } }
    Spacer(modifier.drawWithCache {
        val ends=listOf(V(-W-.7f,-.9f),V(W+.7f,-.9f),V(W+.7f,L+.5f,1.6f),V(-W-.7f,L+.5f,1.6f)).map(::look)
        val x0=ends.minOf { it.x }; val x1=ends.maxOf { it.x }; val y0=ends.minOf { it.y }; val y1=ends.maxOf { it.y }
        val k=min(size.width/(x1-x0),size.height*.97f/(y1-y0))
        fun p(v:V)=look(v).let { Offset(size.width/2+(it.x-(x0+x1)/2)*k,size.height/2+(it.y-(y0+y1)/2)*k) }
        fun shape(vararg v:V)=Path().apply { v.forEachIndexed { i,q -> p(q).let { if(i==0) moveTo(it.x,it.y) else lineTo(it.x,it.y) } }; close() }
        fun strip(a:V,b:V,wide:Float=.07f)=if(a.x==b.x) shape(V(a.x-wide,a.y),V(a.x+wide,a.y),V(b.x+wide,b.y),V(b.x-wide,b.y)) else shape(V(a.x,a.y-wide*1.5f),V(b.x,b.y-wide*1.5f),V(b.x,b.y+wide*1.5f),V(a.x,a.y+wide*1.5f))
        val court=shape(V(-W,0f),V(W,0f),V(W,L),V(-W,L))
        val s=4.115f; val near=L/2-6.4f; val far=L/2+6.4f
        val lines=listOf(strip(V(-W,0f),V(-W,L)),strip(V(W,0f),V(W,L)),strip(V(-s,0f),V(-s,L)),strip(V(s,0f),V(s,L)),strip(V(-W,0f),V(W,0f),.1f),strip(V(-W,L),V(W,L),.1f),
            strip(V(-s,near),V(s,near)),strip(V(-s,far),V(s,far)),strip(V(0f,near),V(0f,far)),strip(V(0f,0f),V(0f,.35f)),strip(V(0f,L-.35f),V(0f,L)))
        val mown=if(look.label=="Grass") (0 until 10 step 2).map { i -> val a=-W+i*W/5; shape(V(a,0f),V(a+W/5,0f),V(a+W/5,L),V(a,L)) } else emptyList()
        val n=L/2; val net=(-14..14).map { i -> val x=i*(W+.9f)/14; Triple(p(V(x,n)),p(V(x,n,.914f+.156f*abs(x)/(W+.9f))),x) }
        val tape=Path().apply { net.forEachIndexed { i,(_,t,_) -> if(i==0) moveTo(t.x,t.y) else lineTo(t.x,t.y) } }
        val mesh=Path().apply { net.forEachIndexed { i,(b,_,_) -> if(i==0) moveTo(b.x,b.y) else lineTo(b.x,b.y) }; net.reversed().forEach { lineTo(it.second.x,it.second.y) }; close() }
        fun size(v:V)=(p(V(v.x+.5f,v.y,v.z)).x-p(V(v.x-.5f,v.y,v.z)).x)
        onDrawBehind {
            drawPath(court,look.court); mown.forEach { drawPath(it,Color.White.copy(.07f)) }
            lines.forEach { drawPath(it,Color.White.copy(.94f)) }
            val t=time.floatValue; val i=(t/shot).toInt()
            for(j in 0..5) { val at=((i-j)+bounce)*shot; if(at in 0f..t) { val b=ball(at); val c=p(V(b.x,b.y)); val w=size(b)*.34f; drawOval(look.mark.copy(.75f-j*.12f),c-Offset(w/2,w*.3f),Size(w,w*.6f)) } }
            val now=ball(t); val behind=now.y>n
            fun net() { drawPath(mesh,Color.Black.copy(.3f)); net.forEach { (b,u,_) -> drawLine(Color.White.copy(.22f),b,u,1.dp.toPx()) }; drawPath(tape,Color.White,style=Stroke(4.dp.toPx(),cap=StrokeCap.Round))
                listOf(net.first(),net.last()).forEach { (b,u,_) -> drawLine(Color(0xFF14181C),b,u-Offset(0f,3.dp.toPx()),5.dp.toPx(),StrokeCap.Round) } }
            fun flight() {
                val g=p(V(now.x,now.y)); val r=(size(now)*.17f).coerceAtLeast(3.5.dp.toPx())
                drawOval(Color.Black.copy(.32f),g-Offset(r*1.2f,r*.55f),Size(r*2.4f,r*1.1f))
                for(j in 9 downTo 1) { val q=ball(max(0f,t-j*.018f)); drawCircle(Color(0xFFDDF24B).copy(.34f-j*.032f),r*(1-j*.05f),p(q)) }
                drawCircle(Color(0xFFDDF24B),r,p(now)); drawCircle(Color.White.copy(.55f),r*.35f,p(now)-Offset(r*.3f,r*.35f))
            }
            if(behind) { flight(); net() } else { net(); flight() }
        }
    })
}

@Composable private fun Scoreboard(m:Rubber,look:Surface,open:Boolean,modifier:Modifier,toggle:()->Unit) {
    val played=m.state!=When.Next
    Column(modifier.clip(RoundedCornerShape(10.dp)).background(tar2).then(if(played) Modifier.clickable(onClick=toggle) else Modifier)) {
        Row(Modifier.fillMaxWidth().background(if(m.state==When.Live) liveRed else look.around).padding(horizontal=14.dp,vertical=7.dp)) {
            T(when(m.state) { When.Live->"On court"; When.Past->if(open && m.how.isNotBlank()) m.how else "Finished"; else->"${weekday(m.start).take(3)} ${clock(m.start)}" },14,bold,Color.White); Spacer(Modifier.weight(1f)); T(m.court,14,color=Color.White,lines=1)
        }
        @Composable fun line(p:Player,other:Player) = Row(Modifier.fillMaxWidth().heightIn(min=44.dp).padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) {
            val lead=!open || p.won || m.state==When.Live
            Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically) {
                T(p.short,17,if(open && p.won) black else bold,if(lead) paper else dim,Modifier.weight(1f,false),1)
                p.seed?.let { T("  $it",13,color=dim,lines=1) }
            }
            if(open) p.sets.forEachIndexed { i,(g,tb) -> val up=g>(other.sets.getOrNull(i)?.first ?: 0)
                Row(Modifier.width(30.dp),horizontalArrangement=Arrangement.Center) { T("$g",19,if(up) black else FontWeight.Normal,if(up) paper else dim); if(tb!=null && !up) T("$tb",11,color=dim) } }
        }
        Spacer(Modifier.height(5.dp)); line(m.a,m.b); Rule(tar3); line(m.b,m.a)
        if(played) T(if(open) "Tap to hide" else "Tap for the score",14,if(open) FontWeight.Normal else bold,if(open) dim else paper,Modifier.fillMaxWidth().padding(vertical=10.dp),align=TextAlign.Center)
        else Spacer(Modifier.height(8.dp))
    }
}

/** Works back from the last round, so every match sits beside the one that fed it. */
@Composable private fun Bracket(all:List<Rubber>,look:Surface,wide:Boolean,hide:()->Unit) {
    val rounds=all.groupBy { place(it.round) }
    val last=rounds.keys.max()
    val depth=if(wide) 4 else 3
    val levels=mutableListOf<List<Rubber?>>(rounds.getValue(last))
    for(r in last-1 downTo max(rounds.keys.min(),last-depth+1)) {
        val pool=rounds[r].orEmpty()
        levels.add(0,levels[0].flatMap { m -> listOf(m?.a,m?.b).map { p -> if(p==null || p.name==undecided) null else pool.firstOrNull { it.a.name==p.name || it.b.name==p.name } } })
    }
    Column {
        Heading("The draw",hide)
        Row(Modifier.fillMaxWidth().height((levels[0].size*72).coerceAtLeast(150).dp)) {
            levels.forEachIndexed { i,level ->
                Column(Modifier.weight(1f).fillMaxHeight()) { level.forEach { m -> Box(Modifier.weight(1f).fillMaxWidth(),contentAlignment=Alignment.Center) {
                    if(m==null) Box(Modifier.fillMaxWidth().height(60.dp).border(1.dp,rule,RoundedCornerShape(8.dp)))
                    else Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if(i==levels.lastIndex && level.size==1) look.around else tar2).padding(horizontal=10.dp,vertical=5.dp)) { listOf(m.a,m.b).forEach { p -> Row(verticalAlignment=Alignment.CenterVertically) {
                        T(p.short,15,if(p.won) black else FontWeight.Normal,if(p.won) paper else dim,Modifier.weight(1f),1); T(p.sets.joinToString(" ") { "${it.first}" }+(if(!p.won && m.how=="Retired") " ret." else if(!p.won && m.how=="Walkover") "w/o" else ""),14,if(p.won) bold else FontWeight.Normal,if(p.won) paper else dim,lines=1) } } }
                } } }
                if(i<levels.lastIndex) Canvas(Modifier.width(24.dp).fillMaxHeight()) {
                    val n=level.size; val h=size.height/n; val s=1.5.dp.toPx(); val mid=size.width/2
                    for(j in 0 until n/2) { val a=h*(2*j+.5f); val b=a+h; drawLine(dim,Offset(0f,a),Offset(mid,a),s); drawLine(dim,Offset(0f,b),Offset(mid,b),s); drawLine(dim,Offset(mid,a),Offset(mid,b),s); drawLine(dim,Offset(mid,(a+b)/2),Offset(size.width,(a+b)/2),s) }
                }
            }
        }
        Row(Modifier.padding(top=8.dp)) { levels.forEachIndexed { i,_ -> T(roundName(roundOrder[last-levels.lastIndex+i]),14,color=dim,modifier=Modifier.weight(1f)); if(i<levels.lastIndex) Spacer(Modifier.width(24.dp)) } }
    }
}

@Composable private fun Rankings(men:Boolean,look:Surface,hide:()->Unit) {
    val load by produceState<Result<List<Ranked>>?>(null,men) { value=null; value=try { Result.success(tennisRanking(men)) } catch(e:CancellationException) { throw e } catch(e:Exception) { Result.failure(e) } }
    val rows=load?.getOrNull()?.take(20)
    Column {
        Heading(if(men) "ATP rankings, top 20" else "WTA rankings, top 20",hide)
        if(rows.isNullOrEmpty()) T(if(load==null) "Loading rankings…" else "Rankings didn’t load. Try again in a minute.",color=dim)
        else { val top=rows.maxOf { it.points }.coerceAtLeast(1); rows.forEach { r -> Row(Modifier.fillMaxWidth().height(40.dp),verticalAlignment=Alignment.CenterVertically) {
            T("${r.place}",19,black,modifier=Modifier.width(44.dp)); T(r.name,17,bold,modifier=Modifier.width(230.dp),lines=1)
            Box(Modifier.weight(1f)) { Box(Modifier.fillMaxWidth(r.points/top.toFloat()).height(16.dp).background(look.court,RoundedCornerShape(topEnd=4.dp,bottomEnd=4.dp))) }
            T("${r.points}",16,bold,modifier=Modifier.width(78.dp),align=TextAlign.End) } } }
    }
}
