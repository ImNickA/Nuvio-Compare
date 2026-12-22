package com.nuvio.app.features.livetv

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.*
import com.nuvio.app.features.addons.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.json.*
import kotlin.time.Clock

@Composable private fun Strip(content:@Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(9.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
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
    val playReplay by rememberUpdatedState(onVod)
    DisposableEffect(Unit) {
        val stop = observeReplay { slug,title,url ->
            playReplay(LiveTvVodPlayback("f1-$slug",title,url,emptyMap(),"hls",null))
        }
        onDispose { stop() }
    }
    val ui by remember { LiveTvRepository.ensureChannelsLoaded(); LiveTvRepository.uiState }.collectAsState()
    val addons by AddonRepository.uiState.collectAsState()
    val f1=addons.addons.enabledAddons().firstOrNull { it.manifest?.id=="community.f1live" }
    val links=LocalUriHandler.current
    @Suppress("DEPRECATION")
    val clipboard=androidx.compose.ui.platform.LocalClipboardManager.current
    var movi by remember { mutableStateOf(emptyList<MoviItem>()) }
    var showExternal by remember { mutableStateOf(false) }
    var moviNote by remember { mutableStateOf("") }
    var fetchingMovi by remember { mutableStateOf(false) }
    var guide by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableIntStateOf(3) }
    var tab by rememberSaveable { mutableStateOf(0) }
    var now by remember { mutableStateOf(Clock.System.now().toEpochMilliseconds()) }
    var index by rememberSaveable { mutableStateOf(grandsPrix.indexOfFirst { sessionEnd("Race",it.start)>now }.let { if(it<0) grandsPrix.lastIndex else it }) }
    val gp=grandsPrix[index]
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
    fun check(replay:Boolean,videoOnly:Boolean=false, sources:suspend ()->List<LiveTvChannel>) {
        clear()
        val token=generation
        isReplay=replay
        activeTest=true
        message="Looking for streams…"
        playback=scope.launch {
            try {
                val options=withTimeoutOrNull(16000L) { sources() }.orEmpty()
                if(token!=generation) return@launch
                picks=if(videoOnly) emptyList() else options
                message="Testing video startup…"
                val first=fastest(options)
                if(token!=generation) return@launch
                message=when {
                    options.isEmpty() -> "No direct links returned. Try another channel or the guide."
                    first==null && videoOnly -> "No video frame received. Web pages stay blocked."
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
    LaunchedEffect(scroll) { scroll.collect { if(guide) guide=false else clear() } }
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
    fun channels(f:Int) { clear(); filter=f; guide=false; tab=3 }
    val go:(Int)->Unit={ clear(); guide=false; if(it==3) filter=3; tab=it }
    val directory="https://iptv-org.github.io/iptv/categories/sports.m3u"
    @Composable fun status() {
        if(!activeTest && message.isBlank()) return
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(tar2).padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            T(message,16,bold)
            Strip {
                Btn(if(activeTest) "Cancel" else "Clear") { clear() }
                picks.forEachIndexed { n,channel -> Btn("Source ${n+1}") { val replay=isReplay; clear(); play(channel,replay) } }
            }
        }
    }
    @Composable fun watch(f:Int,vararg sites:Pair<String,String>) = Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
        T("Watch it here",24,black)
        T("These open channels from your own playlists.",color=dim)
        Btn("▶  ${channelFilters[f]} channels",Color.White,tar,tall=true) { channels(f) }
        if(sites.isNotEmpty()) {
            T("Official sites, which may show results",color=dim)
            Strip { sites.forEach { (name,url) -> Btn("$name ↗") { links.openUri(url) } } }
        }
    }
    when {
        guide -> Column(Modifier.fillMaxSize().background(tar)) {
            SportBar(3,true,go) { Btn("Back to sport channels") { guide=false } }
            LiveTvScreen(Modifier.weight(1f),scroll,onChannel,onVod)
        }
        tab==0 -> F1Home(now,index,{ clear(); index=it },go,{ channels(0) },{ round,session,slug -> openRaceRoom(round,session,slug) },scroll) {
            val matches=archives.filter { it.title.contains(gp.season.toString()) && (it.title.contains(gp.title,true) || it.title.contains(gp.track,true)) }
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                if(matches.isNotEmpty()) {
                    T("From your F1 Live add-on",18,bold)
                    Strip { matches.forEachIndexed { n,it ->
                        val type=when {
                            it.title.contains("qual",true) -> "Qualifying"
                            it.title.contains("sprint",true) -> "Sprint"
                            it.title.contains("practice",true) -> "Practice"
                            else -> "Replay"
                        }
                        val label="$type ${n+1}"
                        Btn(label) { check(true) { resolve(it.copy(title=gp.track+" · "+label)) } }
                    } }
                    status()
                }
                if(gp.season==2026) archive2026[gp.round to "Race"]?.let { slug ->
                    Btn("FullRaces · Play in Nuvio") { openRaceRoom(gp.round,"Race",slug) }
                    T("External players may show ads or spoilers.",14,color=dim)
                }
                watch(0,"F1 TV" to "https://f1tv.formula1.com/","Channel 4" to "https://www.channel4.com/programmes/formula-1")
            }
        }
        tab==1 -> FootballHome(now,go,{ channels(1) },scroll) { watch(1,"BBC iPlayer" to "https://www.bbc.co.uk/iplayer","ITVX" to "https://www.itv.com/watch","UEFA.tv" to "https://www.uefa.tv/") }
        tab==2 -> TennisHome(now,go,{ channels(2) },scroll) { watch(2,"BBC iPlayer" to "https://www.bbc.co.uk/iplayer","Tennis TV" to "https://www.tennistv.com/") }
        else -> {
            val mine=remember(filter,ui.channels,ui.favoriteChannelIds) { ui.channels.filter { fits(filter,it) }.sortedByDescending { (if(it.id in ui.favoriteChannelIds) 4 else 0)+(if(it.name.contains("Sky",true)) 2 else 0) } }
            val addon=if(filter!=0) emptyList() else live.mapIndexed { n,item ->
                val onboard=Regex("on.?board|driver cam|cockpit",RegexOption.IGNORE_CASE).containsMatchIn(item.title)
                val safe=when {
                    onboard -> "Onboard "+(entries26.entries.firstOrNull { item.title.contains(it.value.first.substringAfterLast(" "),true) }?.key ?: "")
                    item.title.contains("sky",true) -> "Sky Sports F1"
                    item.title.contains("f1 tv",true) -> "F1 TV"
                    else -> "F1 Live"
                }+" · ${n+1}"
                Tile("addon-$n",safe,"F1 Live add-on. Tests each source first",null,false) { check(false) { resolve(item.copy(title=safe)) } }
            }
            val provider=if(filter!=0) emptyList() else movi.mapIndexedNotNull { n,item ->
                if(item.direct==null && !showExternal) return@mapIndexedNotNull null
                Tile("movi-$n",item.name,if(item.direct!=null) "MoviTV · Direct" else "MoviTV · Try in StrymTV ↗",null,false) {
                    clear()
                    val url=item.direct
                    if(url!=null) check(false,videoOnly=true) { listOf(LiveTvChannel("movi-$n",item.name,url)) }
                    else item.handoff?.let {
                        moviNote="If playback fails, open the original playlist in StrymTV."
                        try { links.openUri(it) } catch(_:Exception) { moviNote="Could not open StrymTV. Use the original playlist in that app." }
                    }
                }
            }
            val tiles=addon+provider+mine.distinctBy { it.id }.map { c ->
                val on=ui.epgPrograms[c.id]?.firstOrNull { it.isAiringAt(now) }
                Tile("channel-"+c.id,c.name,on?.title ?: c.playlistName ?: "Live TV",on?.progressAt(now),c.id in ui.favoriteChannelIds) { clear(); onChannel(c) }
            }
            SportChannels(filter,tiles,{ status() },if(filter==0 && movi.isNotEmpty()) "No direct video from MoviTV. Add a direct playlist or choose a different provider." else if(ui.isLoading) "Your playlists are still loading." else "Add a playlist in Live TV settings, or open the full guide.",{ clear(); filter=it },go,{ clear(); guide=true },scroll) {
                Strip {
                    val sky=mine.filter { it.name.contains("sky",true) && it.name.contains("f1",true) }
                    if(filter==0 && sky.size>1) Btn("▶  Play the fastest Sky F1 feed",Color.White,tar) { check(false) { sky } }
                    if(filter==0) { if(f1==null) Btn("Set up F1 Live ↗") { links.openUri("https://stremio-addons.net/addons/f1-live") } else Btn(if(loading) "Checking F1 Live…" else "Refresh F1 Live") { refresh++ } }
                    if(filter==0) {
                        Btn(if(fetchingMovi) "Checking MoviTV…" else if(movi.isEmpty()) "Load MoviTV F1" else "Refresh MoviTV F1") {
                            if(!fetchingMovi) {
                                fetchingMovi=true
                                scope.launch {
                                    try {
                                        movi=withTimeoutOrNull(12000L) { readMovi(fetchAddonResponseText(moviPlaylist,true)) }.orEmpty()
                                        showExternal=false
                                        moviNote=if(movi.isEmpty()) "No compatible entries returned." else ""
                                    } catch(e:CancellationException) { throw e }
                                    catch(_:Exception) { moviNote="Could not refresh MoviTV. Try again later." }
                                    finally { fetchingMovi=false }
                                }
                            }
                        }
                    }
                    if(ui.playlists.none { it.source==directory }) Btn("Add IPTV-org sports list") { LiveTvRepository.addPlaylistUrl("IPTV-org Sports",directory) }
                }
                if(filter==0 && movi.isNotEmpty()) {
                    val external=movi.count { it.direct==null }
                    T("MoviTV   /   ${movi.size-external} direct links · $external encoded",17,bold)
                    if(external>0) {
                        T("Video only in Nuvio. Encoded entries require an external player, which may show pop-ups.",14,color=dim)
                        Btn("Paste video link") {
                            clear()
                            val raw=clipboard.getText()?.text?.trim().orEmpty()
                            val url=if(raw.length in 9..4096 && raw.none { it.isWhitespace() })
                                readMovi("#EXTINF:-1,Video\n"+raw).singleOrNull()?.direct else null
                            if(url==null) moviNote="Copy a direct HTTPS video link from your player first."
                            else {
                                moviNote=""
                                check(false,videoOnly=true) { listOf(LiveTvChannel("movi-paste","F1 · Pasted video",url)) }
                            }
                        }
                        Btn(if(showExternal) "Hide external entries" else "Show StrymTV entries") { showExternal=!showExternal }
                        if(showExternal) T("Experimental. Tapping an external entry leaves Nuvio.",14,color=dim)
                    }
                }
                if(filter==0 && moviNote.isNotBlank()) T(moviNote,14,color=dim)
                if(filter==0 && f1!=null && !loading && live.isEmpty()) T("F1 Live returned no channels. It may only list them on race weekends.",14,color=dim)
            }
        }
    }
}

internal expect fun openRaceRoom(round:Int,session:String,slug:String)

internal expect fun observeReplay(play:(String,String,String)->Unit):()->Unit

internal expect fun watchSplits(start:Long,session:String,update:(String)->Unit):()->Unit
