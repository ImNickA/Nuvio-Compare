package com.nuvio.app.features.livetv

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

// Shared look for the Sports tab: colours, text, buttons, top bar and the live banner.
internal val tar=Color(0xFF17191B)
internal val tar2=Color(0xFF212427)
internal val tar3=Color(0xFF2D3135)
internal val rule=Color(0xFF3B4045)
internal val paper=Color(0xFFF4F3EF)
internal val dim=Color(0xFFB3B7BA)
internal val liveRed=Color(0xFFC8101C)
internal val black=FontWeight.Black
internal val bold=FontWeight.Bold

internal fun Modifier.tapAt(action:androidx.compose.ui.input.pointer.PointerInputScope.(Offset)->Unit)=pointerInput(Unit) { detectTapGestures { action(it) } }

@Composable internal fun T(text:String,size:Int=15,weight:FontWeight=FontWeight.Normal,color:Color=paper,modifier:Modifier=Modifier,lines:Int=Int.MAX_VALUE,align:TextAlign?=null) {
    Text(text,modifier,color=color,fontSize=size.sp,fontWeight=weight,lineHeight=(size*1.25f).sp,maxLines=lines,overflow=TextOverflow.Ellipsis,textAlign=align)
}
@Composable internal fun Btn(label:String,fill:Color=tar3,ink:Color=paper,modifier:Modifier=Modifier,tall:Boolean=false,click:()->Unit) {
    Box(modifier.heightIn(min=if(tall) 50.dp else 44.dp).clip(RoundedCornerShape(9.dp)).background(fill).clickable(onClick=click).padding(horizontal=if(tall) 22.dp else 14.dp),contentAlignment=Alignment.Center) {
        T(label,if(tall) 16 else 14,bold,ink,lines=1)
    }
}
@Composable internal fun CarTag(code:String,color:Color,modifier:Modifier=Modifier) {
    Row(modifier,verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(6.dp,18.dp).background(color,RoundedCornerShape(2.dp)))
        T(code,15,bold,lines=1)
    }
}
@Composable internal fun Rule(color:Color=rule,thick:Dp=1.dp) { Box(Modifier.fillMaxWidth().height(thick).background(color)) }
@Composable internal fun Fact(value:String,label:String) { Column { T(value,28,black); T(label,14,color=dim) } }

@Composable internal fun Heading(text:String,hide:(()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().padding(bottom=14.dp),verticalAlignment=Alignment.CenterVertically) {
        T(text,26,black,modifier=Modifier.weight(1f))
        if(hide!=null) Btn("Seal again",click=hide)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun FlowFacts(facts:List<Pair<String,String>>) {
    FlowRow(horizontalArrangement=Arrangement.spacedBy(34.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) { facts.forEach { Fact(it.first,it.second) } }
}

@Composable internal fun Grid(cells:List<String>,color:Color=paper,size:Int=15) {
    Row(Modifier.fillMaxWidth().padding(vertical=7.dp)) { cells.forEachIndexed { i,c -> T(c,size,if(i==0) bold else FontWeight.Normal,color,Modifier.weight(1f),1) } }
}


internal val sportNames=listOf("Formula 1","Football","Tennis","Channels")
@Composable internal fun SportBar(current:Int,inset:Boolean,onSport:(Int)->Unit,trailing:@Composable ()->Unit={}) {
    Row(Modifier.fillMaxWidth().then(if(inset) Modifier.statusBarsPadding() else Modifier).padding(start=28.dp,end=28.dp,top=14.dp).heightIn(min=50.dp),verticalAlignment=Alignment.CenterVertically) {
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
            sportNames.forEachIndexed { i,s ->
                Box(Modifier.heightIn(min=44.dp).clickable { if(i!=current) onSport(i) }.padding(end=24.dp),contentAlignment=Alignment.CenterStart) { T(s,16,if(i==current) black else FontWeight.SemiBold,Color.White.copy(if(i==current) 1f else .8f),lines=1) }
            }
        }
        trailing()
    }
}
/** Two or more choices in one dark box. */
@Composable internal fun Switch(options:List<String>,chosen:Int,pick:(Int)->Unit) {
    Row(Modifier.background(Color.Black.copy(.28f),RoundedCornerShape(9.dp)).padding(3.dp)) {
        options.forEachIndexed { i,s -> Btn(s,if(i==chosen) Color.White else Color.Transparent,if(i==chosen) tar else Color.White) { pick(i) } }
    }
}
/** Full-width button at the very top whenever something is on, or about to be. */
@Composable internal fun LiveBanner(title:String,detail:String,live:Boolean,watch:()->Unit) {
    val fill=if(live) liveRed else paper
    val ink=if(live) Color.White else tar
    Row(Modifier.fillMaxWidth().background(fill).statusBarsPadding().clickable(onClick=watch).heightIn(min=84.dp).padding(start=28.dp,end=18.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).background(if(live) Color.White else liveRed,CircleShape))
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) { T(title,25,black,ink,lines=2); T(detail,15,color=ink) }
        Btn(if(live) "▶  Watch live" else "▶  Find a channel",if(live) Color.White else tar,if(live) Color(0xFFA30C17) else Color.White,tall=true,click=watch)
    }
}
@Composable internal fun Tabs(names:List<String>,chosen:String,mark:@Composable ()->Unit,pick:(String)->Unit) {
    Column(Modifier.fillMaxWidth().background(tar)) {
        Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal=28.dp),horizontalArrangement=Arrangement.spacedBy(26.dp)) {
            names.forEach { t -> Column(Modifier.width(IntrinsicSize.Max).clickable { pick(t) }) {
                Box(Modifier.height(50.dp),contentAlignment=Alignment.Center) { T(t,16,if(t==chosen) bold else FontWeight.SemiBold,if(t==chosen) paper else dim,lines=1) }
                Box(Modifier.fillMaxWidth().height(4.dp)) { if(t==chosen) mark() }
            } }
        }
        Rule()
    }
}
/** Covers anything that would give a result away. */
@Composable internal fun Cover(title:String,text:String,action:String,fill:Color,open:()->Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(tar2).padding(24.dp),horizontalAlignment=Alignment.CenterHorizontally) {
        T(title,24,black,align=TextAlign.Center)
        T(text,15,color=dim,modifier=Modifier.widthIn(max=470.dp).padding(vertical=9.dp),align=TextAlign.Center)
        Btn(action,fill,Color.White,Modifier.padding(top=8.dp),true,open)
    }
}
@Composable internal fun Note(title:String,text:String) = Column(Modifier.padding(vertical=20.dp)) { T(title,22,black); Spacer(Modifier.height(6.dp)); T(text,color=dim) }
internal fun inkOn(c:Color)=if(c.luminance()>.36f) Color(0xFF15171A) else Color.White
