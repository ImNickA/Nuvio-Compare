package com.nuvio.app.features.livetv

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.unit.*
import kotlinx.coroutines.flow.Flow

/** One thing that can be played: a playlist channel or an entry from the F1 Live add-on. */
internal class Tile(val key:String,val name:String,val detail:String,val progress:Float?,val star:Boolean,val play:()->Unit)
internal val channelFilters=listOf("Formula 1","Football","Tennis","All sport")
private val patterns=listOf("formula[ ._-]?(1|one)|\\bf1\\b|motorsport|motors tv","football|soccer|uefa|euro |premier league|bbc one|itv ?1|sky sports|tnt sports|bein sport|laliga",
    "tennis|eurosport|sky sports|tnt sports|bbc (one|two)|bein sport","sport|football|soccer|formula|\\bf1\\b|tennis|golf|cricket|rugby|racing|espn|dazn|uefa|boxing|\\bnba\\b|\\bnfl\\b").map { Regex(it,RegexOption.IGNORE_CASE) }
internal fun fits(filter:Int,channel:LiveTvChannel)=patterns[filter].containsMatchIn(channel.name) || filter==3 && channel.group?.contains("sport",true)==true
private val fields=listOf(Color(0xFF8C1420),Color(0xFF1F6B3A),Color(0xFF134478),Color(0xFF3A2D66))

@Composable internal fun SportChannels(filter:Int,tiles:List<Tile>,status:@Composable ()->Unit,empty:String,onFilter:(Int)->Unit,onSport:(Int)->Unit,onGuide:()->Unit,scroll:Flow<Unit>,tools:@Composable ()->Unit) {
    val grid=rememberLazyGridState()
    LaunchedEffect(scroll) { scroll.collect { grid.animateScrollToItem(0) } }
    LaunchedEffect(filter) { grid.scrollToItem(0) }
    Column(Modifier.fillMaxSize().background(tar)) {
        Column(Modifier.fillMaxWidth().background(fields[filter])) {
            SportBar(3,true,onSport) { Btn("Full TV guide",Color.White,tar,click=onGuide) }
            Column(Modifier.padding(horizontal=28.dp,vertical=16.dp)) {
                T(if(filter==3) "Every sports channel" else "${channelFilters[filter]} channels",40,black); Spacer(Modifier.height(12.dp))
                Switch(channelFilters,filter,onFilter)
            }
        }
        LazyVerticalGrid(GridCells.Adaptive(250.dp),Modifier.weight(1f),grid,PaddingValues(start=28.dp,end=28.dp,top=18.dp,bottom=130.dp),verticalArrangement=Arrangement.spacedBy(12.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            item(span={ GridItemSpan(maxLineSpan) }) { Column(verticalArrangement=Arrangement.spacedBy(10.dp)) { tools(); status() } }
            if(tiles.isEmpty()) item(span={ GridItemSpan(maxLineSpan) }) { Note("No channels here yet",empty) }
            items(tiles.size,key={ tiles[it].key }) { i -> val t=tiles[i]
                Column(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(10.dp)).background(tar2).clickable(onClick=t.play)) {
                    Column(Modifier.weight(1f).padding(horizontal=16.dp,vertical=13.dp)) {
                        T(t.name,19,black,lines=1); Spacer(Modifier.height(3.dp)); T(t.detail,14,color=dim,lines=1); Spacer(Modifier.weight(1f))
                        Row { T("▶  Play",15,bold); Spacer(Modifier.weight(1f)); if(t.star) T("★",16,color=Color(0xFFFFD12E)) }
                    }
                    Box(Modifier.fillMaxWidth().height(4.dp).background(tar3)) { t.progress?.let { Box(Modifier.fillMaxWidth(it).fillMaxHeight().background(paper)) } }
                }
            }
        }
    }
}
