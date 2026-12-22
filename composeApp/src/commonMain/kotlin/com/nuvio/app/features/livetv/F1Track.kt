package com.nuvio.app.features.livetv

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.*

private val carYellow=Color(0xFFFFE14D)
private val F1Track.path get()=lap?.points ?: outline

/** Maps track coordinates into a box, rotated the way the circuit is usually drawn. */
private fun fit(points:List<Offset>,size:Size,pad:Float,degrees:Float):(Offset)->Offset {
    val a=-degrees*PI.toFloat()/180f
    val co=cos(a); val si=sin(a)
    fun turn(p:Offset)=Offset(p.x*co-p.y*si,p.x*si+p.y*co)
    val q=points.map(::turn)
    val x0=q.minOf { it.x }; val x1=q.maxOf { it.x }; val y0=q.minOf { it.y }; val y1=q.maxOf { it.y }
    val k=min((size.width-2*pad)/(x1-x0),(size.height-2*pad)/(y1-y0)).coerceAtLeast(0f)
    return { p -> turn(p).let { Offset(size.width/2+(it.x-(x0+x1)/2)*k,size.height/2+(it.y-(y0+y1)/2)*k) } }
}
private fun route(points:List<Offset>,close:Boolean=true)=Path().apply {
    points.forEachIndexed { i,p -> if(i==0) moveTo(p.x,p.y) else lineTo(p.x,p.y) }
    if(close) close()
}

@Composable internal fun MiniTrack(track:F1Track,color:Color,width:Dp,modifier:Modifier=Modifier) {
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        val points=track.path.filterIndexed { i,_ -> i%3==0 }
        val line=route(points.map(fit(points,size,2.dp.toPx(),track.rotation)))
        onDrawBehind { drawPath(line,color,style=Stroke(width.toPx(),join=StrokeJoin.Round)) }
    })
}

/** Position around the lap, 0 to 1. Runs at five times real lap pace. */
@Composable internal fun rememberLap(track:F1Track):State<Float> {
    val lap=remember(track) { mutableFloatStateOf(0f) }
    LaunchedEffect(track) {
        val seconds=track.lap?.seconds ?: 90f
        var last=withFrameNanos { it }
        while(true) withFrameNanos { t -> lap.floatValue=(lap.floatValue+min(.1f,(t-last)/1e9f)*5f/seconds)%1f; last=t }
    }
    return lap
}

@Composable internal fun TrackHero(track:F1Track,lap:State<Float>,modifier:Modifier,field:State<Map<String,Float>>?=null) {
    val measure=rememberTextMeasurer()
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        val map=fit(track.path,size,46.dp.toPx(),track.rotation)
        val q=track.path.map(map)
        val whole=route(q)
        val speed=track.lap?.speed
        val low=speed?.min() ?: 0f
        val range=((speed?.max() ?: 1f)-low).coerceAtLeast(1f)
        val placed=mutableListOf<Offset>()
        val style=TextStyle(color=Color.White,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
        val labels=track.corners.mapNotNull { c ->
            val a=-(c.angle+track.rotation)*PI.toFloat()/180f
            val p=map(c.at)+Offset(cos(a),sin(a))*23.dp.toPx()
            if(placed.any { (it-p).getDistance()<16.dp.toPx() } || q.any { (it-p).getDistance()<13.dp.toPx() }) null
            else { placed+=p; measure.measure(c.label,style).let { it to p-Offset(it.size.width/2f,it.size.height/2f) } }
        }
        val dir=(q[1]-q[0]).let { it/it.getDistance().coerceAtLeast(.01f) }
        val across=Offset(-dir.y,dir.x)*14.dp.toPx()
        fun at(u:Float):Offset {
            val j=((u%q.size)+q.size)%q.size
            val i=floor(j).toInt()%q.size
            return lerp(q[i],q[(i+1)%q.size],j-floor(j))
        }
        onDrawBehind {
            drawPath(whole,Color.Black.copy(.3f),style=Stroke(17.dp.toPx(),join=StrokeJoin.Round))
            if(speed==null) drawPath(whole,Color.White,style=Stroke(6.dp.toPx(),join=StrokeJoin.Round))
            else q.indices.forEach { i ->
                val m=(70+185*(speed[i]-low)/range)/255f
                drawLine(Color(m,m,m),q[i],q[(i+1)%q.size],7.dp.toPx(),StrokeCap.Round)
            }
            if(field==null) labels.forEach { (text,p) -> drawText(text,topLeft=p) }
            drawLine(Color.White,q[0]-across,q[0]+across,4.dp.toPx())
            if(field==null) {
                val u=lap.value*q.size
                for(j in 1..8) drawLine(carYellow.copy(.9f-j*.1f),at(u-j*.7f),at(u-j*.7f+.7f),7.dp.toPx(),StrokeCap.Round)
                drawCircle(Color(0xFF17191B),10.5.dp.toPx(),at(u))
                drawCircle(carYellow,7.5.dp.toPx(),at(u))
            } else {
                val taken=mutableListOf<androidx.compose.ui.geometry.Rect>()
                field.value.forEach { (code,fraction) ->
                    val pos=at(fraction*q.size)
                    val label=measure.measure(code,style)
                    val w=label.size.width+8.dp.toPx()
                    val h=label.size.height+2.dp.toPx()
                    val box=listOf(-1f,1f,-2f,2f,-3f,3f).map { step ->
                        val start=pos-Offset(w/2,h/2-step*h)
                        androidx.compose.ui.geometry.Rect(start,androidx.compose.ui.geometry.Size(w,h))
                    }.firstOrNull { rect -> rect.top>=0 && rect.bottom<=size.height && taken.none { it.overlaps(rect) } }
                    if(box!=null) {
                        taken+=box
                        drawLine(carYellow,pos,box.center,1.dp.toPx())
                        drawRoundRect(Color(0xFF17191B),box.topLeft,box.size,androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
                        drawText(label,topLeft=box.topLeft+Offset(4.dp.toPx(),1.dp.toPx()))
                    }
                    drawCircle(Color.Black,5.dp.toPx(),pos)
                    drawCircle(carYellow,3.5.dp.toPx(),pos)
                }
            }
        }
    })
}

@Composable internal fun LapProfile(lapData:F1Lap,lap:State<Float>,modifier:Modifier) {
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        val v=lapData.speed; val n=v.size
        val low=v.min(); val range=(v.max()-low).coerceAtLeast(1f)
        val top=max(12f,lapData.height.max())
        fun x(i:Float)=14.dp.toPx()+(size.width-44.dp.toPx())*i/(n-1)
        val h=size.height
        val pace=route(v.mapIndexed { i,s -> Offset(x(i.toFloat()),h*(.5f-.37f*(s-low)/range)) },false)
        val hill=route(listOf(Offset(x(0f),h*.94f))+lapData.height.mapIndexed { i,z -> Offset(x(i.toFloat()),h*(.92f-.29f*z/top)) }+Offset(x(n-1f),h*.94f))
        onDrawBehind {
            drawPath(hill,Color.White.copy(.34f))
            drawPath(pace,Color.White,style=Stroke(2.2.dp.toPx(),join=StrokeJoin.Round))
            val head=x(lap.value*(n-1))
            drawLine(carYellow,Offset(head,6.dp.toPx()),Offset(head,h-6.dp.toPx()),2.5.dp.toPx())
        }
    })
}
internal fun F1Lap.speedAt(u:Float)=speed[(u*speed.size).toInt().coerceIn(speed.indices)].roundToInt()

@Composable internal fun Kerb(colors:List<Color>,height:Dp,modifier:Modifier=Modifier) {
    Canvas(modifier.fillMaxWidth().height(height)) {
        val w=34.dp.toPx(); val lean=size.height*.27f
        clipRectSafe {
            var i=0
            var x=-w
            while(x<size.width+w) {
                drawPath(route(listOf(Offset(x+lean,0f),Offset(x+w+lean,0f),Offset(x+w,size.height),Offset(x,size.height))),colors[i%3])
                x+=w; i++
            }
        }
    }
}
private inline fun androidx.compose.ui.graphics.drawscope.DrawScope.clipRectSafe(block:androidx.compose.ui.graphics.drawscope.DrawScope.()->Unit) {
    drawContext.canvas.save()
    drawContext.canvas.clipRect(0f,0f,size.width,size.height)
    block()
    drawContext.canvas.restore()
}

/** Position by lap for the whole field, with one driver highlighted. */
@Composable internal fun LapChart(rows:List<F1Result>,order:Map<String,List<Int>>,focus:String,modifier:Modifier) {
    val measure=rememberTextMeasurer()
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        val laps=rows.maxOf { it.laps }.coerceAtLeast(1)
        val left=16.dp.toPx(); val right=54.dp.toPx(); val top=30.dp.toPx()
        fun x(l:Int)=left+(size.width-left-right)*l/laps
        fun y(p:Int)=top+(size.height-top-14.dp.toPx())*(p-1)/21f
        val axis=TextStyle(color=Color(0xFFB3B7BA),fontSize=12.sp)
        val ticks=(0..laps step 10).map { l -> measure.measure(if(l==0) "Grid" else "Lap $l",axis) to x(l) }
        val lines=rows.sortedBy { it.code==focus }.map { r ->
            val points=mutableListOf(0 to if(r.grid>0) r.grid else 22)
            order[r.code].orEmpty().forEachIndexed { i,p -> if(p>0) points+=i+1 to p }
            if(points.size>1 && points.last().first>=laps-3 && !r.time.contains("Retired")) points[points.lastIndex]=points.last().first to r.pos
            val end=points.last()
            val label=if(end.first>=laps-3 || r.code==focus) measure.measure(r.code+if(end.first<laps-3) " out" else "",
                TextStyle(color=Color.White,fontSize=12.sp,fontWeight=FontWeight.Bold)) else null
            Triple(r,points.map { Offset(x(it.first),y(it.second)) },label)
        }
        onDrawBehind {
            ticks.forEach { (t,px) -> drawLine(Color(0xFF2F3337),Offset(px,24.dp.toPx()),Offset(px,size.height)); drawText(t,topLeft=Offset((px-t.size.width/2f).coerceAtLeast(0f),0f)) }
            lines.forEach { (r,p,label) ->
                val on=r.code==focus; val c=f1TeamColor(r.team)
                drawPath(route(p,false),c.copy(if(on) 1f else .42f),style=Stroke((if(on) 5 else 2).dp.toPx(),join=StrokeJoin.Round))
                if(on) { drawCircle(c,6.dp.toPx(),p.first()); drawCircle(c,6.dp.toPx(),p.last()) }
                if(label!=null) drawText(label,topLeft=Offset(p.last().x+10.dp.toPx(),p.last().y-label.size.height/2f))
            }
        }
    })
}

/** Grid on the left, official finish on the right. */
@Composable internal fun GridToFinish(rows:List<F1Result>,modifier:Modifier) {
    val measure=rememberTextMeasurer()
    androidx.compose.foundation.layout.Spacer(modifier.drawWithCache {
        var lane=22-rows.count { it.grid==0 }
        val starts=rows.associate { it.code to if(it.grid>0) it.grid else ++lane }
        val style=TextStyle(color=Color.White,fontSize=13.sp,fontWeight=FontWeight.Bold)
        val pad=78.dp.toPx(); val step=size.height/22f
        fun y(p:Int)=step*(p-.5f)
        val lines=rows.sortedBy { abs(it.grid-it.pos) }.map { r ->
            val a=y(starts.getValue(r.code)); val b=y(r.pos); val w=size.width
            val path=Path().apply { moveTo(pad,a); cubicTo(w*.4f,a,w*.6f,b,w-pad,b) }
            val big=r.grid>0 && abs(r.grid-r.pos)>=6
            Triple(path,f1TeamColor(r.team).copy(if(big) 1f else .5f) to if(big) 5f else 2f,
                listOf(measure.measure("${if(r.grid>0) r.grid.toString() else "Pit"}  ${r.code}",style).let { it to Offset(pad-10.dp.toPx()-it.size.width,a-it.size.height/2f) },
                    measure.measure("${r.code}  ${r.pos}",style).let { it to Offset(w-pad+10.dp.toPx(),b-it.size.height/2f) }))
        }
        onDrawBehind { lines.forEach { (path,ink,text) ->
            drawPath(path,ink.first,style=Stroke(ink.second.dp.toPx()))
            text.forEach { (t,p) -> drawText(t,topLeft=p) }
        } }
    })
}

/** Cumulative luck. Highlighted drivers get their team colour; teammates are dashed. */
@Composable internal fun LuckChart(lines:Map<String,List<Int>>,colors:Map<String,Color>,picks:List<String>,limit:Int,
    marks:Map<String,Set<Int>>,chosen:Pair<String,Int>?,modifier:Modifier,tap:(String,Int)->Unit) {
    val measure=rememberTextMeasurer()
    val current by rememberUpdatedState(tap)
    val hits=remember { mutableListOf<Triple<Offset,String,Int>>() }
    androidx.compose.foundation.layout.Spacer(modifier.tapAt { p -> hits.minByOrNull { (it.first-p).getDistanceSquared() }
        ?.takeIf { (it.first-p).getDistance()<24.dp.toPx() }?.let { current(it.second,it.third) } }.drawWithCache {
        val hi=max(5,lines.values.maxOfOrNull { it.max() } ?: 0); val lo=min(-5,lines.values.minOfOrNull { it.min() } ?: 0)
        val left=38.dp.toPx(); val right=74.dp.toPx(); val top=14.dp.toPx(); val foot=28.dp.toPx()
        fun x(r:Int)=left+(size.width-left-right)*r/limit
        fun y(v:Int)=top+(size.height-top-foot)*(hi-v)/(hi-lo)
        fun step(v:List<Int>)=Path().apply { moveTo(x(0),y(0)); v.forEachIndexed { r,s -> if(r>0) { lineTo(x(r),y(v[r-1])); lineTo(x(r),y(s)) } } }
        val axis=TextStyle(color=Color(0xFFB3B7BA),fontSize=12.sp)
        val gap=if(hi-lo>70) 20 else if(hi-lo>35) 10 else 5
        val rules=(-((-lo)/gap*gap)..hi step gap).map { it to measure.measure(signed(it),axis) }
        val every=if(limit>12) 3 else if(limit>6) 2 else 1
        val rounds=(1..limit).filter { (limit-it)%every==0 }.map { r -> measure.measure(shortTrack(grandsPrix[r-1].track),axis) to x(r) }
        val rest=lines.filterKeys { it !in picks }.values.map(::step)
        val teamSeen=mutableSetOf<Color>()
        val main=picks.filter { it in lines }.map { c -> val col=colors.getValue(c); Triple(step(lines.getValue(c)),col,!teamSeen.add(col)) }
        hits.clear()
        val dots=picks.ifEmpty { lines.keys.toList() }.filter { it in lines }.flatMap { c -> marks[c].orEmpty().map { r -> Triple(Offset(x(r),y(lines.getValue(c)[r])),c,r) } }
        hits+=dots
        var floorY=-1f
        val names=picks.filter { it in lines }.map { c -> measure.measure("$c ${signed(lines.getValue(c).last())}",TextStyle(color=Color.White,fontSize=13.sp,fontWeight=FontWeight.Bold)) to y(lines.getValue(c).last()) }
            .sortedBy { it.second }.map { (t,py) -> val v=max(py-t.size.height/2f,floorY); floorY=v+t.size.height; t to v }
        onDrawBehind {
            rules.forEach { (v,t) -> drawLine(if(v==0) Color(0xFF8D9296) else Color(0xFF2B2F33),Offset(left,y(v)),Offset(size.width-right+4.dp.toPx(),y(v)),(if(v==0) 1.5f else 1f).dp.toPx())
                drawText(t,topLeft=Offset(left-8.dp.toPx()-t.size.width,y(v)-t.size.height/2f)) }
            rounds.forEach { (t,px) -> drawText(t,topLeft=Offset(px-t.size.width/2f,size.height-t.size.height)) }
            rest.forEach { drawPath(it,Color(0xFF7B8186).copy(.55f),style=Stroke(1.6.dp.toPx())) }
            main.forEach { (p,c,dash) ->
                drawPath(p,Color(0xFF17191B),style=Stroke(7.dp.toPx()))
                drawPath(p,c,style=Stroke(3.6.dp.toPx(),join=StrokeJoin.Round,pathEffect=if(dash) PathEffect.dashPathEffect(floatArrayOf(9.dp.toPx(),6.dp.toPx())) else null))
            }
            dots.forEach { (p,c,r) ->
                val on=chosen?.first==c && chosen.second==r
                val s=(if(on) 9f else if(picks.isEmpty()) 3.5f else 6f).dp.toPx()
                drawCircle(if(on) Color.White else Color(0xFF17191B),s+(if(on) 3 else 2).dp.toPx(),p)
                drawCircle(if(picks.isEmpty()) Color(0xFF9AA0A4) else colors.getValue(c),s,p)
            }
            names.forEach { (t,v) -> drawText(t,topLeft=Offset(size.width-right+10.dp.toPx(),v)) }
        }
    })
}
internal fun shortTrack(t:String)=when(t) { "Montreal"->"Mtl"; "Monaco"->"Mco"; "Monza"->"Mza"; "São Paulo"->"Sao"; else->t.take(3) }
