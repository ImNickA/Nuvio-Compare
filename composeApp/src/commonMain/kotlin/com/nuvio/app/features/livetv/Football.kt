package com.nuvio.app.features.livetv

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow

internal class Comp(val key:String,val name:String,field:Long,val table:Boolean=true) { val field=Color(field) }
internal val comps=listOf(Comp("eng.1","Premier League",0xFF4A1259),Comp("uefa.champions","Champions League",0xFF16277A),Comp("uefa.euroq","Euro 2028 qualifying",0xFF0B5A8A),
    Comp("uefa.nations","Nations League",0xFF1D5C63),Comp("eng.fa","FA Cup",0xFF9A1B22,false),Comp("esp.1","La Liga",0xFF9C2A12),Comp("ita.1","Serie A",0xFF0B4FA0),Comp("ger.1","Bundesliga",0xFFA10F1B))
private const val hour=3600000L
private val Match.title get()="${home.short} v ${away.short}"
/** Extra time and shoot-outs give a draw away, so only the first 90 minutes are shown while sealed. */
private fun Match.minute(open:Boolean)=clock.substringBefore("'").toIntOrNull()?.let { if(it>90 && !open) null else it }

@Composable internal fun FootballHome(now:Long,onSport:(Int)->Unit,onWatch:()->Unit,scroll:Flow<Unit>,extras:@Composable ()->Unit={}) {
    var which by rememberSaveable { mutableIntStateOf(0) }
    var picked by rememberSaveable { mutableStateOf<String?>(null) }
    var day by rememberSaveable { mutableStateOf<String?>(null) }
    var tab by rememberSaveable { mutableStateOf("Matches") }
    val games=remember { mutableStateMapOf<String,Match>() }
    val loaded=remember { mutableStateListOf<String>() }
    var failed by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val open=remember { mutableStateListOf<String>() }
    val comp=comps[which]
    val list=rememberLazyListState()
    val scope=rememberCoroutineScope()
    val clock by rememberUpdatedState(now)
    fun add(m:List<Match>) = m.forEach { games[it.id]=it }
    // Today in every competition, then again each minute while something is on.
    LaunchedEffect(Unit) {
        while(true) {
            val busy=games.isEmpty() || games.values.any { it.state==When.Live || it.state==When.Next && it.start-clock in -3*hour..10*60000L }
            if(busy) comps.map { c -> async { try { add(footballMatches(c.key,feedDay(clock))) } catch(e:CancellationException) { throw e } catch(_:Exception) {} } }.awaitAll()
            delay(60000L)
        }
    }
    LaunchedEffect(which,retry) {
        failed=false
        if(comp.key in loaded) return@LaunchedEffect
        try {
            val month=feedDay(clock).take(6).toInt()
            fun later(n:Int)=((month/100*12+month%100-1)+n).let { "${it/12}${(it%12+1).toString().padStart(2,'0')}" }
            listOf(0,1).map { async { footballMatches(comp.key,later(it)) } }.awaitAll().forEach(::add)
            var n=2
            while(n<5 && games.values.none { it.comp==comp.key && it.start>clock }) add(footballMatches(comp.key,later(n++)))
            loaded+=comp.key
        } catch(e:CancellationException) { throw e } catch(_:Exception) { failed=true }
    }
    LaunchedEffect(scroll) { scroll.collect { list.animateScrollToItem(0) } }
    val all=games.values.filter { it.comp==comp.key }.sortedBy { it.start }
    val hero=all.firstOrNull { it.id==picked } ?: all.firstOrNull { it.state==When.Live } ?: all.firstOrNull { it.state==When.Next && it.off==null } ?: all.lastOrNull()
    val days=all.map { longDay(it.start) }.distinct()
    val today=day?.takeIf { it in days } ?: hero?.let { longDay(it.start) }
    val live=games.values.filter { it.state==When.Live }.sortedBy { it.start }
    val soon=games.values.filter { it.state==When.Next && it.off==null && it.start-now in 0..30*60000L }.sortedBy { it.start }
    val strip=rememberLazyListState()
    LaunchedEffect(which,days.size,today) { val at=days.indexOf(today); if(at>=0 && strip.layoutInfo.visibleItemsInfo.none { it.index==at && it.offset>=0 && it.offset+it.size<strip.layoutInfo.viewportEndOffset }) strip.scrollToItem((at-3).coerceAtLeast(0)) }
    fun show(m:Match) { which=comps.indexOfFirst { it.key==m.comp }; picked=m.id; day=longDay(m.start); scope.launch { list.animateScrollToItem(0) } }
    Column(Modifier.fillMaxSize().background(tar)) {
        if(live.isNotEmpty()) LiveBanner(if(live.size==1) "${live[0].title} is live" else "${live.size} matches are live",
            if(live.size==1) comps.first { it.key==live[0].comp }.name else live.take(3).joinToString(", ") { it.title },true) { onWatch() }
        else if(soon.isNotEmpty()) LiveBanner("${soon[0].title} kicks off in ${(soon[0].start-now)/60000} min",comps.first { it.key==soon[0].comp }.name,false) { onWatch() }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide=maxWidth>820.dp
            LazyColumn(Modifier.fillMaxSize(),state=list,contentPadding=PaddingValues(bottom=130.dp)) {
                item {
                    Column(Modifier.fillMaxWidth().background(comp.field)) {
                        SportBar(1,live.isEmpty() && soon.isEmpty(),onSport)
                        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=26.dp,vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            comps.forEachIndexed { i,c -> Btn(c.name+if(live.any { it.comp==c.key }) "  ●" else "",if(i==which) Color.White else Color.Black.copy(.25f),if(i==which) tar else Color.White) { which=i; picked=null; day=null } }
                        }
                        if(hero!=null) Pitch(hero,now,wide,hero.id in open,{ if(hero.id in open) open-=hero.id else open+=hero.id },onWatch)
                        else Box(Modifier.fillMaxWidth().height(340.dp).background(Color(0xFF1F6B3A)),contentAlignment=Alignment.Center) { T(if(failed) "Fixtures didn’t load" else if(comp.key in loaded) "No matches in the next few months" else "Loading fixtures…",22,black) }
                    }
                }
                item {
                    LazyRow(Modifier.fillMaxWidth(),state=strip,contentPadding=PaddingValues(horizontal=24.dp,vertical=10.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                        items(days) { d ->
                            val m=all.filter { longDay(it.start)==d }; val on=d==today
                            Column(Modifier.width(92.dp).clip(RoundedCornerShape(8.dp)).background(if(on) comp.field else Color.Transparent).clickable { day=d; tab="Matches" }.padding(vertical=8.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                                T(weekday(m[0].start).take(3),13,color=if(on) Color.White else dim); T(shortDay(m[0].start),18,black,lines=1)
                                T("${m.size} match${if(m.size>1) "es" else ""}",13,color=if(on) Color.White else dim,lines=1)
                            }
                        }
                    }
                }
                item { Tabs(listOfNotNull("Matches","Table".takeIf { comp.table },"Where to watch"),tab,{ Turf(Modifier.fillMaxSize()) }) { tab=it } }
                if(tab=="Matches") {
                    if(failed) item { Column(Modifier.padding(horizontal=28.dp)) { Note("Fixtures didn’t load","The score service didn’t answer. Your channels still work."); Btn("Try again") { retry++ } } }
                    val shown=all.filter { longDay(it.start)==today }
                    if(shown.isNotEmpty()) item { T(today.orEmpty(),24,black,modifier=Modifier.padding(start=28.dp,top=20.dp,bottom=8.dp)) }
                    items(shown,key={ it.id }) { m -> MatchRow(m,m.id==hero?.id,m.id in open,wide,{ open+=m.id }) { show(m) } }
                    if(shown.any { it.state==When.Past && it.off==null }) item { Row(Modifier.padding(horizontal=28.dp,vertical=12.dp)) {
                        val done=shown.filter { it.state==When.Past }.map { it.id }; val every=done.all { it in open }
                        Btn(if(every) "Hide this day’s scores" else "Show this day’s scores") { if(every) open-=done.toSet() else open+=done.filter { it !in open } }
                    } }
                    item { T("Times are in this device’s time zone.",14,color=dim,modifier=Modifier.padding(horizontal=28.dp,vertical=8.dp)) }
                } else item { Box(Modifier.padding(horizontal=28.dp,vertical=24.dp)) {
                    if(tab=="Table" && comp.table) { val k="table-"+comp.key; if(k in open) League(comp,wide) { open-=k } else Cover("The table is sealed","It gives away results you may not have seen.","Show the table",comp.field) { open+=k } }
                    else extras()
                } }
            }
        }
    }
}

@Composable internal fun Turf(modifier:Modifier) = Canvas(modifier) {
    val w=17.dp.toPx(); var x=0f; var i=0
    while(x<size.width) { drawRect(if(i%2==0) Color(0xFF3FA35F) else Color(0xFFEAF5EC),Offset(x,0f),Size(w,size.height)); x+=w; i++ }
}

/** The pitch: each half in its team's colour, with the score sealed in the centre circle. */
@Composable private fun Pitch(m:Match,now:Long,wide:Boolean,open:Boolean,toggle:()->Unit,watch:()->Unit) {
    val spread=remember(m.id) { Animatable(0f) }
    LaunchedEffect(m.id) { spread.animateTo(1f,tween(700,easing=FastOutSlowInEasing)) }
    val height=if(wide) 356.dp else 300.dp
    val circle=if(wide) 178.dp else 148.dp
    Box(Modifier.fillMaxWidth().height(height).background(Color(0xFF1F6B3A)).drawWithCache {
        val inset=20.dp.toPx(); val field=Rect(inset,inset,size.width-inset,size.height-inset)
        val deep=field.width*.145f; val tall=field.height*.62f; val six=field.width*.05f; val small=field.height*.3f
        val line=Stroke(2.dp.toPx()); val c=field.center; val r=circle.toPx()/2+7.dp.toPx()
        onDrawBehind {
            val half=size.width/2*spread.value
            clipRect(c.x-half,0f,c.x+half,size.height) {
                drawRect(m.home.color,Offset.Zero,Size(c.x,size.height)); drawRect(m.away.color,Offset(c.x,0f),Size(c.x,size.height))
                val band=size.width/14
                for(i in 0 until 14 step 2) drawRect(Color.Black.copy(.09f),Offset(i*band,0f),Size(band,size.height))
            }
            fun side(color:Color,left:Boolean) {
                fun x(d:Float)=if(left) field.left else field.right-d
                drawRect(color,Offset(x(deep),c.y-tall/2),Size(deep,tall),style=line)
                drawRect(color,Offset(x(six),c.y-small/2),Size(six,small),style=line)
                drawRect(color,Offset(if(left) field.left-9.dp.toPx() else field.right,c.y-small/4),Size(9.dp.toPx(),small/2),style=line)
                val spot=if(left) field.left+deep*.67f else field.right-deep*.67f
                drawCircle(color,2.5.dp.toPx(),Offset(spot,c.y))
                val edge=if(left) field.left+deep else field.right-deep
                clipRect(if(left) edge else 0f,0f,if(left) size.width else edge,size.height) { drawCircle(color,deep*.55f,Offset(spot,c.y),style=line) }
                val x0=if(left) field.left else field.right; val k=11.dp.toPx()
                drawArc(color,if(left) 0f else 90f,90f,false,Offset(x0-k,field.top-k),Size(2*k,2*k),style=line)
                drawArc(color,if(left) 270f else 180f,90f,false,Offset(x0-k,field.bottom-k),Size(2*k,2*k),style=line)
                clipRect(if(left) 0f else c.x,0f,if(left) c.x else size.width,size.height) { drawRect(color,field.topLeft,field.size,style=line) }
            }
            side(inkOn(m.home.color).copy(.24f),true); side(inkOn(m.away.color).copy(.24f),false)
            drawLine(Color.White,Offset(c.x,field.top),Offset(c.x,field.bottom),2.dp.toPx())
            clipRect(0f,0f,c.x,size.height) { drawCircle(inkOn(m.home.color),r,c,style=Stroke(3.dp.toPx())) }
            clipRect(c.x,0f,size.width,size.height) { drawCircle(inkOn(m.away.color),r,c,style=Stroke(3.dp.toPx())) }
        }
    }) {
        Row(Modifier.fillMaxSize(),verticalAlignment=Alignment.CenterVertically) {
            @Composable fun name(s:Side,home:Boolean) = Column(Modifier.weight(1f).padding(horizontal=if(wide) 38.dp else 28.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                val ink=inkOn(s.color)
                T(s.short,if(s.short.length>12 || !wide) 28 else 40,black,ink,align=TextAlign.Center,lines=3)
                if(open) m.moments.filter { it.home==home && it.kind!='y' }.take(6).forEach { T("${if(it.kind=='r') "Red card, " else ""}${it.player} ${it.label}",14,FontWeight.SemiBold,ink,align=TextAlign.Center,lines=1) }
            }
            name(m.home,true); Spacer(Modifier.width(circle)); name(m.away,false)
        }
        Column(Modifier.align(Alignment.Center).size(circle).clip(CircleShape).background(tar).then(if(m.state!=When.Next && m.off==null) Modifier.clickable(onClick=toggle) else Modifier),verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            when {
                m.off!=null -> T(m.off,20,black,align=TextAlign.Center)
                m.state==When.Next -> { T(clock(m.start),if(wide) 42 else 34,black); T("${weekday(m.start).take(3)} ${shortDay(m.start)}",15,FontWeight.SemiBold) }
                open -> { T("${m.home.score}–${m.away.score}",if(wide) 54 else 42,black,lines=1); T(m.status,15,color=dim); T("Tap to hide",13,color=dim) }
                else -> { T("?–?",if(wide) 46 else 36,black); T("Tap for score",15,bold) }
            }
        }
    }
    Column(Modifier.fillMaxWidth().background(tar2).padding(horizontal=28.dp,vertical=14.dp)) {
        if(m.state!=When.Next && m.off==null) { Clockline(m,open); Spacer(Modifier.height(12.dp)) }
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                val wait=(m.start-now)/60000
                T(when { m.off!=null->"This match is ${m.off.lowercase()}"; m.state==When.Live->m.minute(open)?.let { "$it minutes in" } ?: "On now"; m.state==When.Past->"Finished"
                    wait>1440->"${wait/1440} day${if(wait>=2880) "s" else ""}${if(wait%1440>=60) " ${wait%1440/60} h" else ""} to kick-off"; wait>0->"${wait/60} h ${wait%60} min to kick-off"; else->"Due to have kicked off" },22,black)
                T(m.venue,15,color=dim,lines=1)
            }
            if(m.state!=When.Past && m.off==null) Btn(if(m.state==When.Live) "▶  Watch live" else "Find a channel",if(m.state==When.Live) liveRed else tar3,Color.White,tall=true,click=watch)
        }
    }
}

/** Kick-off to full time. Goals and cards appear only once the score is open. */
@Composable private fun Clockline(m:Match,open:Boolean) {
    val end=maxOf(90,if(open) m.moments.maxOfOrNull { it.minute } ?: 90 else 90)
    val at=if(m.state==When.Past) end else m.minute(open)?.coerceAtMost(end) ?: end
    Canvas(Modifier.fillMaxWidth().height(if(open) 46.dp else 22.dp)) {
        val y=size.height/2; val pad=9.dp.toPx(); fun x(v:Int)=pad+(size.width-2*pad)*v/end
        drawLine(rule,Offset(x(0),y),Offset(x(end),y),5.dp.toPx(),StrokeCap.Round)
        drawLine(Color.White,Offset(x(0),y),Offset(x(at),y),5.dp.toPx(),StrokeCap.Round)
        drawLine(dim,Offset(x(45),y-8.dp.toPx()),Offset(x(45),y+8.dp.toPx()),2.dp.toPx())
        if(open) m.moments.forEach { e ->
            val p=Offset(x(e.minute.coerceIn(0,end)),y+(if(e.home) -14 else 14).dp.toPx())
            if(e.kind=='g') { drawCircle(Color.White,7.dp.toPx(),p); drawCircle(if(e.home) m.home.color else m.away.color,4.5.dp.toPx(),p) }
            else drawRoundRect(if(e.kind=='r') Color(0xFFFF4A3D) else Color(0xFFF2C53D),p-Offset(3.dp.toPx(),5.dp.toPx()),Size(6.dp.toPx(),10.dp.toPx()),CornerRadius(1.dp.toPx()))
        }
        if(m.state==When.Live) { drawCircle(tar2,10.dp.toPx(),Offset(x(at),y)); drawCircle(Color.White,7.dp.toPx(),Offset(x(at),y)) }
    }
}

@Composable private fun MatchRow(m:Match,on:Boolean,open:Boolean,wide:Boolean,reveal:()->Unit,pick:()->Unit) {
    Column(Modifier.padding(horizontal=20.dp)) {
        Row(Modifier.fillMaxWidth().heightIn(min=66.dp).clip(RoundedCornerShape(8.dp)).background(if(on) tar3 else Color.Transparent).clickable(onClick=pick).padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
            Box(Modifier.width(if(wide) 92.dp else 78.dp)) { when { m.off!=null->T(m.off,13,color=dim,lines=1)
                m.state==When.Live->T(m.minute(open)?.let { "$it’" } ?: "Live",20,black,Color(0xFFFF6B60)); m.state==When.Past->T("Finished",14,color=dim); else->T(clock(m.start),22,black,lines=1) } }
            T(m.home.short,17,bold,modifier=Modifier.weight(1f),align=TextAlign.End,lines=2)
            Box(Modifier.padding(horizontal=10.dp).size(7.dp,30.dp).background(m.home.color,RoundedCornerShape(2.dp)).border(1.dp,Color.White.copy(.3f),RoundedCornerShape(2.dp)))
            Box(Modifier.width(74.dp),contentAlignment=Alignment.Center) {
                if(m.state==When.Next || m.off!=null) T("v",16,color=dim) else if(open) T("${m.home.score}–${m.away.score}",24,black,lines=1) else Btn("Score",click=reveal)
            }
            Box(Modifier.padding(horizontal=10.dp).size(7.dp,30.dp).background(m.away.color,RoundedCornerShape(2.dp)).border(1.dp,Color.White.copy(.3f),RoundedCornerShape(2.dp)))
            T(m.away.short,17,bold,modifier=Modifier.weight(1f),lines=2)
            if(wide) T(m.venue.substringBefore(","),14,color=dim,modifier=Modifier.width(190.dp),lines=1,align=TextAlign.End)
        }
        Rule(tar3)
    }
}

@Composable private fun League(comp:Comp,wide:Boolean,hide:()->Unit) {
    val load by produceState<Result<List<Pair<String,List<TableRow>>>>?>(null,comp) { value=null; value=try { Result.success(footballTable(comp.key)) } catch(e:CancellationException) { throw e } catch(e:Exception) { Result.failure(e) } }
    val groups=load?.getOrNull()
    Column {
        Heading("Table",hide)
        if(groups==null) T(if(load==null) "Loading the table…" else "The table didn’t load. Try again in a minute.",color=dim)
        groups?.forEach { (name,rows) ->
            if(groups.size>1) T(name,19,black,modifier=Modifier.padding(top=14.dp,bottom=4.dp))
            @Composable fun line(place:String,team:String,cells:List<String>,mark:Color?,head:Boolean) = Row(Modifier.fillMaxWidth().height(if(head) 30.dp else 42.dp),verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.size(5.dp,26.dp).background(mark ?: Color.Transparent,RoundedCornerShape(2.dp)))
                T(place,17,black,modifier=Modifier.width(44.dp).padding(start=12.dp),lines=1); T(team,if(head) 13 else 17,if(head) FontWeight.Normal else bold,if(head) dim else paper,Modifier.weight(1f),1)
                cells.forEachIndexed { i,c -> T(c,if(head) 13 else if(i==cells.lastIndex) 19 else 16,if(i==cells.lastIndex && !head) black else FontWeight.Normal,if(head || i<cells.lastIndex) dim else paper,Modifier.width(if(wide) 78.dp else 48.dp),1,TextAlign.End) }
            }
            line("","Team",if(wide) listOf("Played","Won","Drawn","Lost","Goal diff.","Points") else listOf("P","W","D","L","GD","Pts"),null,true)
            rows.forEach { r -> Rule(tar3); line("${r.place}",r.name,listOf(r.played,r.won,r.drawn,r.lost,r.difference,r.points),r.mark,false) }
            FlowKey(rows.mapNotNull { r -> r.mark?.let { c -> r.meaning?.let { it to c } } }.distinct())
        }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun FlowKey(keys:List<Pair<String,Color>>) = FlowRow(Modifier.padding(vertical=12.dp),horizontalArrangement=Arrangement.spacedBy(20.dp)) {
    keys.forEach { (t,c) -> Row(verticalAlignment=Alignment.CenterVertically) { Box(Modifier.size(5.dp,16.dp).background(c)); Spacer(Modifier.width(8.dp)); T(t,14,color=dim) } }
}
