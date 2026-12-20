package app.metromayhem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlinx.coroutines.*

private val bg=Color(0xff101923)
private val panel=Color(0xff192633)
private val raised=Color(0xff213242)
private val ink=Color(0xffedf4f4)
private val muted=Color(0xffa5b7c5)
private val lime=Color(0xff6ce6ce)
private val amber=Color(0xffffc16b)
private val shape=RoundedCornerShape(20.dp)

@Composable expect fun TrackLocation(enabled:Boolean,onLocation:(Origin)->Unit,onError:(String)->Unit)
@Composable expect fun LocationAction(onLocation: (Origin)->Unit,onError:(String)->Unit)

@Composable private fun Label(s:String, color:Color=muted) {
    Text(s,color=color,fontSize=12.sp,fontWeight=FontWeight.Bold,letterSpacing=1.sp)
}
@Composable private fun Action(s:String, onClick:()->Unit, primary:Boolean=false) {
    Button(onClick=onClick, colors=ButtonDefaults.buttonColors(containerColor=if(primary) lime else raised,contentColor=if(primary) bg else ink),
        shape=RoundedCornerShape(14.dp)) { Text(s,fontWeight=FontWeight.Bold) }
}
@Composable private fun CardBox(content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().background(panel,shape).padding(18.dp), verticalArrangement=Arrangement.spacedBy(10.dp), content=content)
}

@Composable fun RaceApp() {
    val saved=remember { loadRace() }
    var points by remember { mutableStateOf(saved?.points ?: demo) }
    var origin by remember { mutableStateOf(saved?.origin?.let { if(it.name=="Current location") it.copy(name="Last GPS fix") else it } ?: stations.first()) }
    var deadline by remember { mutableStateOf(saved?.deadline ?: (epochMillis()+300*60_000L)) }
    var now by remember { mutableStateOf(epochMillis()) }
    var simTime by remember { mutableStateOf<String?>(null) }
    var simRemaining by remember { mutableStateOf(0) }
    var simBackup by remember { mutableStateOf<Saved?>(null) }
    fun advanceSimulation(amount:Int) {
        val time=simTime ?: return
        val step=amount.coerceIn(0,simRemaining)
        simTime=addLocalMinutes(time,step).takeIf { it.isNotBlank() } ?: time
        simRemaining=(simRemaining-step).coerceAtLeast(0)
    }
    var tab by remember { mutableStateOf(0) }
    var dialog by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<Checkpoint?>(null) }
    var completing by remember { mutableStateOf<Checkpoint?>(null) }
    var committing by remember { mutableStateOf<Recommendation?>(null) }
    val scope=rememberCoroutineScope()
    var committedRouteError by remember { mutableStateOf("") }
    var loadingCommittedRoute by remember { mutableStateOf(false) }
    var commitment by remember { mutableStateOf(saved?.commitment) }
    var selected by remember { mutableStateOf<Recommendation?>(null) }
    var selectedFrom by remember { mutableStateOf(origin.id) }
    var results by remember { mutableStateOf(emptyList<Recommendation>()) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var updated by remember { mutableStateOf(0L) }
    var refresh by remember { mutableStateOf(0) }
    var forced by remember { mutableStateOf<String?>(null) }
    var showChoices by remember { mutableStateOf(false) }
    var tracking by remember { mutableStateOf(false) }
    var finish by remember { mutableStateOf(saved?.finish) }
    var buffer by remember { mutableStateOf(saved?.buffer ?: 2) }
    var walkingSpeed by remember { mutableIntStateOf(saved?.walkingSpeed ?: 48) }
    var geekMode by remember { mutableStateOf(saved?.geekMode ?: false) }
    val trace=remember { mutableStateMapOf<Triple<String,String,String>,TraceRequest>() }
    var traceSelection by remember { mutableStateOf(emptySet<Pair<String,String>>()) }
    var showDiscarded by remember { mutableStateOf(false) }
    var showExplored by remember { mutableStateOf(false) }
    var reserve by remember { mutableStateOf(saved?.reserve ?: 10) }
    var key by remember { mutableStateOf(saved?.key ?: "") }
    var auth by remember { mutableStateOf(saved?.auth ?: TflAuth.SUBSCRIPTION) }
    var backupKey by remember { mutableStateOf(saved?.backupKey ?: "") }
    fun exitSimulation() {
        val backup=simBackup ?: return
        points=backup.points;origin=backup.origin;deadline=backup.deadline
        finish=backup.finish;buffer=backup.buffer;reserve=backup.reserve;key=backup.key;auth=backup.auth;backupKey=backup.backupKey
        commitment=backup.commitment;walkingSpeed=backup.walkingSpeed;geekMode=backup.geekMode
        simTime=null;simBackup=null;simRemaining=0;tracking=false;forced=null
    }
    var live by remember { mutableStateOf<LivePlan?>(null) }
    var planContext by remember { mutableStateOf<List<Any?>?>(null) }
    var retainedPlan by remember { mutableStateOf(false) }
    var retryAt by remember { mutableStateOf(0L) }
    var searchError by remember { mutableStateOf(false) }
    var tflProxies by remember { mutableStateOf(emptyList<TestProxy>()) }
    var useTflProxies by remember { mutableStateOf(false) }
    val api=remember(key,auth,backupKey,tflProxies,useTflProxies) {
        Transit(key,auth,backupKey,if(useTflProxies) tflProxies else emptyList())
    }
    DisposableEffect(api) { onDispose { api.close() } }
    var testingTfl by remember { mutableStateOf(false) }
    var testCooldown by remember { mutableLongStateOf(0L) }
    val planner=remember(api) { LivePlanner(api,key.isNotBlank()) }
    val requestQueue by planner.queue.collectAsState()
    val searchStatus by planner.searchStatus.collectAsState()
    SideEffect {
        planner.onTrace=if(geekMode) { event ->
            trace[Triple(event.from,event.to,event.departure)]=event
            if(trace.size>600) trace.remove(trace.keys.first())
        } else null
        planner.onSelection=if(geekMode) { selection -> traceSelection=selection.edges } else null
    }
    LaunchedEffect(geekMode) {
        if(!geekMode) { trace.clear();traceSelection=emptySet();showDiscarded=false;showExplored=false }
    }
    TrackLocation(tracking,{next ->
        if(locationMoved(origin,next)) origin=next
    },{tracking=false;message=it})
    LaunchedEffect(Unit) { while(true) { now=epochMillis(); delay(1000) } }
    LaunchedEffect(points,origin,deadline,finish,buffer,reserve,key,auth,backupKey,simBackup,commitment,walkingSpeed,geekMode) {
        val backup=simBackup
        if(backup==null) saveRace(points,origin,deadline,finish,buffer,reserve,key,auth,backupKey,commitment,walkingSpeed,geekMode)
        else saveRace(backup.points,backup.origin,backup.deadline,backup.finish,backup.buffer,backup.reserve,backup.key,backup.auth,backup.backupKey,backup.commitment,backup.walkingSpeed,backup.geekMode)
    }
    val committedPoint=commitment?.let { c -> points.find { it.id==c.checkpointId && !it.done } }
    val activeCommitment=commitment?.takeIf { committedPoint!=null && simTime==null }
    val planningOrigin=if(activeCommitment!=null && committedPoint!=null)
        Origin(StationNames.resolve(committedPoint.station,committedPoint.stationLabel),checkpointStation(committedPoint)) else origin
    val commitmentReady=activeCommitment==null || now>=activeCommitment.readyAt
    LaunchedEffect(geekMode) {
        if(geekMode) {
            var from=StationNames.resolve(planningOrigin.id,planningOrigin.name)
            traceSelection=results.map { stop ->
                val to=StationNames.resolve(stop.checkpoint.station,stop.checkpoint.stationLabel)
                (from to to).also { from=to }
            }.toSet()
        }
    }
    LaunchedEffect(points,planningOrigin,activeCommitment,commitmentReady,deadline,finish,buffer,reserve,walkingSpeed,forced,refresh,planner,simTime,simRemaining,testingTfl,testCooldown) {
        if(testingTfl || testCooldown>epochMillis()) return@LaunchedEffect
        val context=listOf(points,planningOrigin,activeCommitment,deadline,finish,buffer,reserve,walkingSpeed,forced,planner,simTime,simRemaining)
        val previous=live?.takeIf { planContext==context && it.plan.order.isNotEmpty() }
        retainedPlan=false
        searchError=false
        busy=true; message=""
        if(previous==null) { results=emptyList(); live=null; planContext=null; updated=0L }
        fun display(snapshot:LivePlan) {
            live=snapshot
            planContext=context
            results=snapshot.plan.order.mapIndexedNotNull { i,index ->
                snapshot.legs[i]?.let { Recommendation(snapshot.points[index],it,0.0) }
            }
            updated=snapshot.updated
            message=if(snapshot.failed>0) "${snapshot.failed} travel estimates unavailable."
                else if(snapshot.plan.order.isEmpty()) "No checkpoint fits the remaining time."
                else ""
        }
        var latest:LivePlan?=null
        try {
            planner.build(planningOrigin,points.filter { it.id!=activeCommitment?.checkpointId },deadline,buffer,finish,reserve,forced,
                simTime,if(simTime!=null) simRemaining else null,if(commitmentReady) null else activeCommitment?.readyAt,walkingSpeed) { snapshot ->
                latest=snapshot
                // Keep a usable route visible while a compatible refresh is in progress.
                if(previous==null) display(snapshot)
            }
            val replacement=latest
            if(previous!=null && replacement!=null) {
                val limited=RouteIssue.RATE_LIMIT in replacement.issues || RouteIssue.KEY_REJECTED in replacement.issues
                if(limited || (replacement.plan.order.isEmpty() && replacement.failed>0)) {
                    retainedPlan=true
                    display(previous.copy(issues=replacement.issues))
                } else display(replacement)
            }
        } catch (e:CancellationException) { throw e }
        catch (_:Exception) {
            if(previous!=null) { retainedPlan=true; display(previous) }
            searchError=true
            message="Route search stopped before it could finish."
        }
        finally { busy=false }
    }
    LaunchedEffect(testCooldown) {
        if(testCooldown>0) {
            delay((testCooldown-epochMillis()).coerceAtLeast(0))
            testCooldown=0L
        }
    }
    LaunchedEffect(Unit) { while(true) { delay(120000); if(!busy && simTime==null) refresh++ } }
    LaunchedEffect(live,busy,planner) {
        retryAt=0L
        if(!busy && live?.issues?.containsKey(RouteIssue.RATE_LIMIT)==true) {
            val wait=planner.cooldownMillis()+1000
            retryAt=epochMillis()+wait
            delay(wait)
            retryAt=0L
            refresh++
        }
    }
    val mins=simTime?.let { simRemaining.toLong() } ?: ((deadline-now+59999)/60000).coerceAtLeast(0)
    val seconds=simTime?.let { simRemaining*60L } ?: ((deadline-now)/1000).coerceAtLeast(0)
    val score=points.filter { it.done }.sumOf { it.points+it.bonus }
    val feasible=results
    val current=feasible.firstOrNull()
    val arrivalMinutes=remember(feasible,buffer,activeCommitment,commitmentReady) {
        var elapsed=if(activeCommitment==null) 0 else ((activeCommitment.readyAt-epochMillis()+59999)/60000).toInt().coerceAtLeast(0)
        feasible.map { stop ->
            val travel=stop.estimate.minutes
            val arrival=elapsed+travel+(if(travel>0) buffer else 0)
            elapsed=arrival+stop.checkpoint.service
            arrival
        }
    }
    MaterialTheme(colorScheme=darkColorScheme(primary=lime,background=bg,surface=panel,onBackground=ink,onSurface=ink)) {
        Column(Modifier.fillMaxSize().background(bg).safeDrawingPadding()) {
            val scroll=rememberScrollState()
            Column((if(tab==2) Modifier.weight(1f).fillMaxWidth()
                else Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(horizontal=20.dp,vertical=8.dp)),
                verticalArrangement=Arrangement.spacedBy(if(tab==2) 0.dp else 14.dp)) {
                when(tab) {
                    0 -> {
                        if(testCooldown>now) Text("TfL test cooldown · planning resumes in ${(testCooldown-now+999)/1000}s",color=amber)
                        if(simTime!=null) {
                            Text("SIMULATION · Changes are temporary",color=violet,fontWeight=FontWeight.Bold)
                            SimulationBar(simTime,onStart={dialog="simulation"},onExit={exitSimulation()},
                                onEdit={dialog="simulation"},onAdvance={advanceSimulation(it)})
                        }
                        if(points == demo) CardBox {
                            Text("Example checkpoints",color=gold,fontWeight=FontWeight.Bold)
                            Text("Import your event list before racing.",color=muted)
                            Action("Import checkpoints",{tab=1;dialog="csv"},true)
                        }
                        Row(Modifier.fillMaxWidth().background(raised,shape).padding(14.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            StatTile("clock",if(seconds<60) "${seconds}s" else "${seconds/3600}h ${(seconds%3600)/60}m",
                                "Time left",sky,Modifier.weight(1f))
                            Box(Modifier.width(1.dp).height(36.dp).background(muted.copy(alpha=.25f)))
                            Spacer(Modifier.width(14.dp))
                            StatTile("score","$score","Points",gold,Modifier.weight(.8f))
                        }
                        if(simTime==null) {
                            TextButton(onClick={dialog="raceFinish"}) {
                                Glyph("flag",mint,18.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Finish · ${londonDateTime(deadline).replace('T',' ')}",color=mint,fontSize=14.sp)
                            }
                        }
                        if(activeCommitment!=null && committedPoint!=null) CardBox {
                            Label("COMMITTED CHECKPOINT",gold)
                            Text(committedPoint.name,color=ink,fontWeight=FontWeight.Bold,fontSize=20.sp)
                            Text("Expected arrival · ${londonNow(activeCommitment.arrivalAt).substring(11,16)}",color=muted)
                            Text("Onward planning from ${londonNow(activeCommitment.readyAt).substring(11,16)}",color=sky,fontWeight=FontWeight.Bold)
                            if(commitmentReady) Text("Estimated task time has passed. Confirm completion when checked in.",color=muted,fontSize=12.sp)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Button(onClick={
                                    val route=activeCommitment.route
                                    if(route!=null) {
                                        selected=Recommendation(committedPoint,route,0.0)
                                        selectedFrom=activeCommitment.from.ifBlank { origin.id };dialog="route"
                                    } else scope.launch {
                                        loadingCommittedRoute=true;committedRouteError=""
                                        try {
                                            val from=StationNames.resolve(origin.id,origin.name)
                                            val to=StationNames.resolve(committedPoint.station,committedPoint.stationLabel)
                                            val fetched=api.journey(from,to)
                                            if(commitment?.checkpointId==committedPoint.id) {
                                                commitment=commitment?.copy(route=fetched,from=from)
                                                selected=Recommendation(committedPoint,fetched,0.0);selectedFrom=from;dialog="route"
                                            }
                                        } catch(e:CancellationException) { throw e }
                                        catch(_:Exception) { committedRouteError="Route unavailable. Try again when connected." }
                                        finally { loadingCommittedRoute=false }
                                    }
                                },enabled=!loadingCommittedRoute,colors=ButtonDefaults.buttonColors(containerColor=lime,contentColor=bg)) {
                                    Text(if(loadingCommittedRoute) "Loading…" else "View route",fontWeight=FontWeight.Bold)
                                }
                                activeCommitment.route?.let { TransportIcons(it) }
                            }
                            if(committedRouteError.isNotBlank()) Text(committedRouteError,color=coral,fontSize=12.sp)

                            TextButton(onClick={
                                val remaining=((activeCommitment.arrivalAt-epochMillis()+59999)/60000).toInt().coerceAtLeast(0)
                                committing=Recommendation(committedPoint,activeCommitment.route?.copy(minutes=remaining) ?: Estimate(remaining,emptyList()),0.0)
                                dialog="commit"
                            }) { Text("Adjust arrival time",color=lime) }
                            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                TextButton(onClick={completing=committedPoint;dialog="complete"}) { Text("Record completion",color=lime) }
                                TextButton(onClick={
                                    commitment=null;forced=null;refresh++;dialog="origin"
                                }) { Text("Reset to here and now",color=gold) }
                            }
                        }
                        if(current!=null) {
                            val area=remember(current.checkpoint,planningOrigin) {
                                val from=StationDistances.position(planningOrigin.id,planningOrigin.name)
                                val km=from?.let { StationDistances.kilometres(it,current.checkpoint.station) }
                                listOfNotNull(km?.let { formatDistance(it) },CheckpointAreas.describe(current.checkpoint)).joinToString(" · ")
                            }
                            Column(Modifier.fillMaxWidth().background(Color(0xff19352f),shape)
                                .border(1.dp,mint.copy(alpha=.65f),shape).padding(12.dp),
                                verticalArrangement=Arrangement.spacedBy(5.dp)) {
                                Label(if(activeCommitment!=null) "NEXT AFTER COMMITTED STOP" else "NEXT CHECKPOINT",mint)
                                Text(current.checkpoint.name,fontSize=22.sp,lineHeight=25.sp,
                                    fontWeight=FontWeight.ExtraBold,color=ink)
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Glyph("pin",mint,15.dp)
                                    Text(area,color=muted,fontSize=12.sp,maxLines=2,
                                        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                }
                                Text("${current.estimate.minutes}m travel · ${current.checkpoint.service}m task · ${current.checkpoint.points+current.checkpoint.bonus} pts",
                                    color=sky,fontWeight=FontWeight.SemiBold,fontSize=14.sp)
                                TransportIcons(current.estimate)
                                if(current.estimate.legs.any { it.disrupted })
                                    Text("Route disruption",color=coral,fontWeight=FontWeight.Bold,fontSize=12.sp)
                                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    val canCommit=activeCommitment==null && simTime==null
                                    Button(onClick={
                                        if(canCommit) { committing=current;dialog="commit" }
                                        else { selected=current;selectedFrom=planningOrigin.id;dialog="route" }
                                    },colors=ButtonDefaults.buttonColors(containerColor=mint,contentColor=bg),
                                        shape=RoundedCornerShape(12.dp),modifier=Modifier.weight(1f),
                                        contentPadding=PaddingValues(horizontal=8.dp,vertical=6.dp)) {
                                        Glyph("route",bg,17.dp)
                                        Spacer(Modifier.width(6.dp))
                                        Text(if(canCommit) "On my way" else "View route",fontWeight=FontWeight.Bold,fontSize=14.sp)
                                    }
                                    if(canCommit) TextButton(onClick={selected=current;selectedFrom=planningOrigin.id;dialog="route"},
                                        contentPadding=PaddingValues(horizontal=8.dp)) {
                                        Text("Route",color=mint,fontWeight=FontWeight.Bold)
                                    }
                                    HomeStopMenu(current,canCommit=false,
                                        canRecord=activeCommitment==null,
                                        onCommit={committing=current;dialog="commit"},
                                        onRecord={completing=current.checkpoint;dialog="complete"})
                                }
                            }
                        } else CardBox {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Glyph(if(busy) "route" else "warning",if(busy) sky else gold,25.dp)
                                Text(if(busy && live!=null) "Checking more connections…" else if(busy) "Finding live journeys…"
                                    else message.ifBlank { "Add a checkpoint to begin." },color=ink)
                            }
                            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth(),color=mint)
                            else Action("Refresh routes",{planner.invalidate();refresh++})
                        }
                        if(searchError) {
                            Column(Modifier.fillMaxWidth().background(coral.copy(alpha=.10f),shape).padding(14.dp),
                                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Text("Route search stopped",color=coral,fontWeight=FontWeight.Bold)
                                Text("The displayed plan may be incomplete.",color=muted,fontSize=13.sp)
                                TextButton(onClick={refresh++}) { Text("Retry search",color=lime) }
                            }
                        }
                        if(retryAt>0L) {
                            val remaining=((retryAt-now+999)/1000).coerceAtLeast(0)
                            Row(Modifier.fillMaxWidth().background(gold.copy(alpha=.12f),shape).padding(14.dp),
                                verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Glyph("clock",gold,22.dp)
                                Column(Modifier.weight(1f)) {
                                    Text("Route checks paused",color=gold,fontWeight=FontWeight.Bold,fontSize=14.sp)
                                    Text("Automatically retrying in ${remaining/60}:${(remaining%60).toString().padStart(2,'0')}",
                                        color=ink,fontSize=14.sp)
                                }
                            }
                        }
                        if(feasible.size>1) {
                            var showAll by remember { mutableStateOf(false) }
                            Column(Modifier.fillMaxWidth().background(panel,shape).padding(12.dp),
                                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text("Upcoming stops",color=mint,fontWeight=FontWeight.Bold,fontSize=15.sp)
                                feasible.drop(1).take(if(showAll) Int.MAX_VALUE else 3).forEachIndexed { index,r ->
                                    val area=remember(r.checkpoint) { CheckpointAreas.describe(r.checkpoint) }
                                    if(index>0) HorizontalDivider(color=raised)
                                    Row(Modifier.fillMaxWidth().clickable {
                                        selected=r;selectedFrom=feasible[index].checkpoint.station;dialog="route"
                                    }.padding(vertical=6.dp),verticalAlignment=Alignment.CenterVertically,
                                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                        Text("${index+2}".padStart(2,'0'),color=mint,fontWeight=FontWeight.Bold,fontSize=13.sp)
                                        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                                            Text(r.checkpoint.name,color=ink,fontWeight=FontWeight.Bold,fontSize=15.sp,
                                                maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            Text(area,color=muted,fontSize=12.sp,maxLines=1,
                                                overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            Text("${r.estimate.minutes}m · ~${arrivalMinutes[index+1]}m to arrival",
                                                color=sky,fontSize=12.sp,maxLines=2,
                                                overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                            TransportIcons(r.estimate)
                                        }
                                        if(r.estimate.legs.any { it.disrupted }) Glyph("warning",coral,16.dp)
                                    }
                                }
                                if(feasible.size>4) TextButton(onClick={showAll=!showAll},contentPadding=PaddingValues(0.dp)) {
                                    Text(if(showAll) "Show fewer" else "Show all ${feasible.size-1} upcoming",color=lime,fontSize=12.sp)
                                }
                            }
                        }
                        if(retainedPlan) {
                            Text("Showing the last usable route · live refresh incomplete. Check for disruptions before travelling.",
                                color=gold,fontSize=14.sp)
                        } else if(busy && current!=null) {
                            Text("Showing the previous route while checking updates.",color=gold,fontSize=14.sp)
                        }
                        if(live!=null && (busy || live!!.checked<live!!.total)) {
                            val l=live!!
                            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Text("Provisional plan · ${l.checked}/${l.total} routes checked",color=gold,fontSize=14.sp)
                                LinearProgressIndicator(progress={if(l.total==0) 1f else l.checked.toFloat()/l.total},
                                    modifier=Modifier.fillMaxWidth(),color=gold)
                            }
                        }
                        CardBox {
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Glyph("pin",sky,22.dp)
                                Column(Modifier.weight(1f)) {
                                    Label("FROM",sky)
                                    Text(origin.name,color=ink,fontWeight=FontWeight.SemiBold,fontSize=16.sp)
                                }
                                TextButton(onClick={dialog="origin"}) {Text(if(tracking) "GPS on" else "Change",color=mint)}
                            }
                            HorizontalDivider(color=raised)
                            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                                Glyph("flag",if(finish==null) gold else mint,22.dp)
                                Column(Modifier.weight(1f)) {
                                    Label("FINISH",if(finish==null) gold else mint)
                                    Text(finish?.name ?: "Not set",color=if(finish==null) gold else ink,fontSize=16.sp)
                                }
                                TextButton(onClick={dialog="finish"}) {Text(if(finish==null) "Set" else "Change",color=mint)}
                            }
                        }
                        if(live!=null && live!!.plan.order.isNotEmpty()) {
                            val l=live!!
                            CardBox {
                                Label("PLAN SUMMARY",mint)
                                Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                    StatTile("score","${l.plan.points}","Potential pts",gold,Modifier.weight(1f))
                                    StatTile("pin","${l.plan.order.size}","Stops",mint,Modifier.weight(.75f))
                                }
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Glyph("clock",sky,17.dp)
                                    Text("${l.plan.minutes} min planned",color=sky,fontSize=14.sp,fontWeight=FontWeight.Bold)
                                }
                                if(l.forecastChecked>0) Text("${l.forecastChecked} onward legs checked at planned times",color=muted,fontSize=12.sp)
                                Text("${(mins-l.plan.minutes-(l.plan.finishMinutes ?: 0)-(if(finish!=null) reserve+buffer else 0)).coerceAtLeast(0)} min spare (approx.)",color=mint,fontSize=13.sp,fontWeight=FontWeight.Bold)
                                if(finish!=null && l.plan.finishMinutes!=null) Row(verticalAlignment=Alignment.CenterVertically,
                                    horizontalArrangement=Arrangement.spacedBy(5.dp)) {
                                    Glyph("flag",mint,16.dp)
                                    Text("${finish!!.name} · ${l.plan.finishMinutes}m + ${reserve}m reserve",color=muted,fontSize=12.sp)
                                }
                            }
                        }
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Label("PLANNED STOPS")
                                Text(if(busy) "Updating…" else if(updated>0) "Updated ${((now-updated)/60000).coerceAtLeast(0)} min ago" else "No live update yet",color=muted,fontSize=12.sp)
                            }
                            TextButton(onClick={forced=null;planner.invalidate();refresh++}) {
                                Glyph("route",mint,18.dp);Spacer(Modifier.width(5.dp));Text("Refresh live routes",color=mint)
                            }
                        }
                        if(live?.issues?.isNotEmpty()==true) {
                            val issues=live!!.issues
                            Column(Modifier.fillMaxWidth().background(coral.copy(alpha=.10f),shape).padding(12.dp),
                                verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                                    Glyph("warning",coral,19.dp)
                                    Text("Unavailable estimates",color=coral,fontWeight=FontWeight.Bold,fontSize=14.sp)
                                }
                                issues.forEach { (reason,count) ->
                                    Text("$count · ${when(reason) {
                                        RouteIssue.KEY_REJECTED -> "TfL rejected the key · check Settings"
                                        RouteIssue.RATE_LIMIT -> {
                                            val limited=api.stats.value.limitedKey
                                            if(limited.isBlank()) "App request pacing" else "TfL rate limit · $limited"
                                        }
                                        RouteIssue.NO_ROUTE -> "No scheduled journey"
                                        RouteIssue.TIMEOUT -> "Request timed out"
                                        RouteIssue.NETWORK -> "Network error"
                                        RouteIssue.INVALID -> "Invalid location or request"
                                        RouteIssue.SERVER -> "TfL service error"
                                    }}",color=muted,fontSize=12.sp)
                                }
                            }
                        }
                        if(live!=null) {
                            val l=live!!
                            CardBox {
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Label("DECIDE YOUR NEXT STOP",lime)
                                        Text("Compare reachable checkpoints",color=ink,fontWeight=FontWeight.Bold)
                                    }
                                    TextButton(onClick={showChoices=!showChoices}) {Text(if(showChoices) "Hide" else "Show",color=lime)}
                                }
                                if(forced!=null) TextButton(onClick={forced=null}) {Text("Release priority",color=lime)}
                                if(showChoices) l.points.forEachIndexed { i,p ->
                                    val route=l.fromOrigin[i]
                                    if(route!=null && p.id!=current?.checkpoint?.id) {
                                        HorizontalDivider(color=raised)
                                        Text(p.name,color=ink,fontWeight=FontWeight.Bold)
                                        Text("${route.minutes} min travel + ${p.service} min task · ${p.points+p.bonus} potential pts",color=muted,fontSize=13.sp)
                                        Row {
                                            TextButton(onClick={selected=Recommendation(p,route,0.0);selectedFrom=planningOrigin.id;dialog="route"}) {Text("Route",color=lime)}
                                            TextButton(onClick={forced=p.id}) {Text("Prioritise next",color=lime)}
                                        }
                                    }
                                }
                            }
                        }
                        Text("Powered by the Transport for London Journey Planner API",color=muted,fontSize=11.sp)
                    }
                    1 -> {
                        var showCompleted by remember { mutableStateOf(false) }
                        val location=remember(origin.id) { StationDistances.coordinates(origin.id) }
                        val distances=remember(location,points) {
                            if(location==null) emptyMap() else points.associate {
                                it.id to StationDistances.kilometres(location,StationNames.resolve(it.station,it.stationLabel))
                            }
                        }
                        val areas=remember(points) { points.associate { it.id to CheckpointAreas.describe(it) } }
                        val listed=remember(points,distances,showCompleted) {
                            points.filter { showCompleted || !it.done }.sortedBy { distances[it.id] ?: Double.POSITIVE_INFINITY }
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text("Checkpoints",fontSize=22.sp,fontWeight=FontWeight.Bold,color=ink)
                                Text("${points.count { it.done }}/${points.size} completed",color=mint,fontSize=12.sp)
                            }
                            if(points.size<16) TextButton(onClick={editing=null;dialog="edit"}) {Text("Add",color=lime)}
                            TextButton(onClick={dialog="csv"}) {Text("Import",color=lime)}
                        }
                        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                            Text(if(location!=null) "Nearest first" else "Checkpoint list",
                                color=muted,fontSize=12.sp,modifier=Modifier.weight(1f))
                            TextButton(onClick={showCompleted=!showCompleted}) {
                                Text(if(showCompleted) "Hide completed" else "Show completed",color=lime,fontSize=12.sp)
                            }
                        }
                        Column(Modifier.fillMaxWidth().background(panel,RoundedCornerShape(14.dp))) {
                            if(listed.isEmpty()) Text("No remaining checkpoints.",Modifier.padding(12.dp),color=muted)
                            listed.forEachIndexed { index,p ->
                                if(index>0) HorizontalDivider(color=raised)
                                CompactCheckpointRow(p,areas[p.id].orEmpty(),distances[p.id],
                                    onComplete={
                                        if(p.done) points=points.map { if(it.id==p.id) it.copy(done=false) else it }
                                        else { completing=p;dialog="complete" }
                                    },onEdit={editing=p;dialog="edit"})
                            }
                        }
                    }
                    2 -> {
                        var showDone by remember { mutableStateOf(false) }
                        var showPlan by remember { mutableStateOf(true) }
                        var options by remember { mutableStateOf(false) }
                        val visible=points.filter { showDone || !it.done }
                        val unmapped=visible.count { StationDistances.position(it.station,it.stationLabel)==null }
                        Box(Modifier.fillMaxSize()) {
                            CheckpointMap(visible,origin,Modifier.fillMaxSize(),
                                feasible,planningOrigin,arrivalMinutes,showPlan,
                                activeCommitment?.route,committedPoint?.takeIf { activeCommitment!=null },
                                if(geekMode) trace.values.toList() else emptyList(),traceSelection,showDiscarded,showExplored)
                            Box(Modifier.align(Alignment.TopStart).padding(10.dp)) {
                                FilledTonalButton(onClick={options=true},
                                    colors=ButtonDefaults.filledTonalButtonColors(containerColor=Color.White,contentColor=Color(0xff16303b))) {
                                    Text("Map  ⋮",fontWeight=FontWeight.Bold)
                                }
                                DropdownMenu(expanded=options,onDismissRequest={options=false},
                                    modifier=Modifier.background(panel)) {
                                    DropdownMenuItem(text={Text("Show proposed route",color=ink)},
                                        leadingIcon={Checkbox(showPlan,onCheckedChange=null)},onClick={showPlan=!showPlan})
                                    DropdownMenuItem(text={Text("Show completed stops",color=ink)},
                                        leadingIcon={Checkbox(showDone,onCheckedChange=null)},onClick={showDone=!showDone})
                                    DropdownMenuItem(text={Text("Geek mode",color=ink)},
                                        leadingIcon={Checkbox(geekMode,onCheckedChange=null)},onClick={geekMode=!geekMode;options=false})
                                    if(geekMode) DropdownMenuItem(text={Text("Run fresh exploration",color=ink)},onClick={
                                        trace.clear();traceSelection=emptySet();planner.invalidate();refresh++;options=false
                                    })
                                    if(geekMode) DropdownMenuItem(text={Text("Show explored links",color=ink)},
                                        leadingIcon={Checkbox(showExplored,onCheckedChange=null)},onClick={showExplored=!showExplored})
                                    if(geekMode && showExplored) DropdownMenuItem(text={Text("Show discarded requests",color=ink)},
                                        leadingIcon={Checkbox(showDiscarded,onCheckedChange=null)},onClick={showDiscarded=!showDiscarded})
                                    DropdownMenuItem(text={Text("Map legend",color=ink)},onClick={options=false;dialog="mapLegend"})
                                }
                            }
                            if(geekMode) {
                                val clockTick=now
                                val cooldown=if(clockTick>0) planner.cooldownMillis() else 0L
                                val pacing=if(requestQueue.queued>0) planner.pacingMillis() else 0L
                                fun countdown(ms:Long):String {
                                    val seconds=(ms+999)/1000
                                    return "${seconds/60}:${(seconds%60).toString().padStart(2,'0')}"
                                }
                                Column(Modifier.align(Alignment.BottomStart).padding(start=8.dp,bottom=24.dp)
                                    .background(Color.White,RoundedCornerShape(8.dp)).padding(8.dp)) {
                                    Text("Geek mode · ${trace.size} explored · ${traceSelection.size} selected",
                                        color=Color(0xff16303b),fontSize=11.sp)
                                    Text("${requestQueue.queued} queued · ${requestQueue.active} active",
                                        color=Color(0xff16303b),fontSize=12.sp,fontWeight=FontWeight.Bold)
                                    Text(searchStatus,color=Color(0xff16303b),fontSize=11.sp)
                                    if(cooldown>0) Text("TfL cooldown · ${countdown(cooldown)}",
                                        color=Color(0xffa34012),fontSize=12.sp)
                                    else if(pacing>0) Text("Request pacing · ${countdown(pacing)}",
                                        color=Color(0xffa34012),fontSize=12.sp)
                                }
                            }
                            if(unmapped>0) Text("$unmapped stops lack coordinates",
                                Modifier.align(Alignment.CenterStart).padding(8.dp).background(Color.White,RoundedCornerShape(8.dp)).padding(8.dp),
                                color=Color(0xff16303b),fontSize=11.sp)
                        }
                    }
                    3 -> {
                        Label("RACE CONTROL",lime)
                        Text("Race settings",fontSize=27.sp,fontWeight=FontWeight.Bold,color=ink)
                        SimulationBar(simTime,onStart={dialog="simulation"},onExit={exitSimulation()},
                            onEdit={dialog="simulation"},onAdvance={advanceSimulation(it)})
                        CardBox {
                            SectionHeading("clock","Race finish",sky)
                            if(simTime==null) {
                                Text(londonDateTime(deadline).replace('T',' '),color=lime,fontSize=20.sp)
                                Text("London local time · $mins minutes remaining",color=muted)
                                Action("Set finish date and time",{dialog="raceFinish"},true)
                            } else {
                                Text("$mins minutes remaining in simulation",color=violet)
                                Action("Edit simulation clock",{dialog="simulation"})
                            }
                        }
                        CardBox {
                            SectionHeading("pin","Starting point",sky)
                            if(tracking) TextButton(onClick={tracking=false}) { Text("Stop GPS updates",color=lime) }
                            Text(origin.name,color=muted)
                            Action("Change origin",{dialog="origin"})
                        }
                        CardBox {
                            SectionHeading("list","Checkpoint data",mint)
                            Text("The initial checkpoints are examples. Replace them with your event's actual list.",color=muted)
                            Action("Load example checkpoints",{dialog="reset"})
                        }
                        CardBox {
                            SectionHeading("flag","Finish and safety",mint)
                            Text(finish?.name ?: "No required finish set",color=muted)
                            Action("Choose finish",{dialog="finish"})
                            if(finish!=null) TextButton(onClick={finish=null}) {Text("Clear finish",color=lime)}
                            Text("Walking speed · ${walkingSpeed/10}.${walkingSpeed%10} km/h",color=ink)
                            Row {
                                Action("−",{walkingSpeed=(walkingSpeed-2).coerceAtLeast(20)})
                                Action("+",{walkingSpeed=(walkingSpeed+2).coerceAtMost(90)})
                            }
                            Text("Used to estimate nearby walking connections during search.",color=muted,fontSize=12.sp)
                            Text("Journey buffer · $buffer min",color=ink)
                            Row { Action("−",{buffer=(buffer-1).coerceAtLeast(0)}); Action("+",{buffer=(buffer+1).coerceAtMost(30)}) }
                            Text("Finish reserve · $reserve min",color=ink)
                            Row { Action("−",{reserve=(reserve-5).coerceAtLeast(0)}); Action("+",{reserve=(reserve+5).coerceAtMost(120)}) }
                        }
                        CardBox {
                            SectionHeading("settings","TfL connection",violet)
                            Text(if(key.isBlank()) "Anonymous access" else "Key configured · ${auth.label}",color=muted)
                            Text("Authentication method",color=ink,fontWeight=FontWeight.Bold)
                            TflAuth.values().forEach { option ->
                                Row(Modifier.fillMaxWidth().clickable { auth=option },verticalAlignment=Alignment.CenterVertically) {
                                    RadioButton(selected=auth==option,onClick=null)
                                    Text(option.label,color=if(auth==option) mint else muted)
                                }
                            }
                            Text("Automatic tries the subscription parameter first and switches to app_key only if TfL rejects the key.",color=muted,fontSize=12.sp)
                            Action("Configure keys",{dialog="key"})
                            Action("Check TfL connection",{dialog="checkTfl"})
                            Action("Rate-limit test",{dialog="rateTest"})
                            Text(if(useTflProxies) "Proxy routing · ${tflProxies.size} endpoints" else "Direct connection",color=muted,fontSize=12.sp)
                            Action("Configure TfL proxies",{dialog="proxySettings"})
                            ConnectionDetails(api,backupKey.isNotBlank())
                            Text("Anonymous access is rate limited. The key is stored in local app preferences.",color=muted,fontSize=12.sp)
                        }
                        Text("Journey times come from TfL and may change. Follow event rules and station guidance.",color=muted,fontSize=13.sp)
                        Text("Metro Mayhem ${BuildInfo.version} · build ${BuildInfo.build}",color=muted,fontSize=12.sp)
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(Modifier.fillMaxWidth().background(panel).padding(horizontal=12.dp,vertical=8.dp),horizontalArrangement=Arrangement.SpaceEvenly) {
                listOf("Race","Checkpoints","Map","Settings").forEachIndexed { i,s ->
                    Column(Modifier.weight(1f).background(if(tab==i) raised else panel,RoundedCornerShape(14.dp)).selectableTab(tab==i) { tab=i }.padding(vertical=10.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                        Glyph(listOf("target","list","pin","settings")[i],if(tab==i) mint else muted,23.dp)
                        Text(s,color=if(tab==i) mint else muted,fontSize=12.sp,fontWeight=FontWeight.Bold)
                    }
                }
            }
        }
        when(dialog) {
            "mapLegend" -> AlertDialog(onDismissRequest={dialog=""},containerColor=panel,
                title={Text("Map legend",color=ink)},
                text={Text("Numbered stops follow the proposed plan. Solid lines show TfL journey paths where available. Dashed lines indicate missing path data. Green circles show checkpoint radii. The blue dot shows your location. Geek mode shows orange requests in progress. Enable Show explored links for historical purple links and red failures. Exploration links connect endpoints. Tap a stop for details.",color=muted)},
                confirmButton={TextButton(onClick={dialog=""}) {Text("Done",color=lime)}})
            "raceFinish" -> RaceFinishDialog(deadline,onDismiss={dialog=""},onSave={deadline=it;dialog=""})
            "simulation" -> SimulationDialog(simTime ?: londonNow(),mins.toInt().coerceIn(1,1440),
                onDismiss={dialog=""},onStart={time,remaining ->
                    if(simBackup==null) simBackup=Saved(points,origin,deadline,finish,buffer,reserve,key,auth,backupKey,commitment,walkingSpeed,geekMode)
                    commitment=null;tracking=false;simTime=time;simRemaining=remaining;forced=null;dialog="";tab=0
                })
            "commit" -> committing?.let { r ->
                var minutes by remember(r) { mutableStateOf(r.estimate.minutes.toString()) }
                val travel=minutes.toIntOrNull()
                AlertDialog(onDismissRequest={dialog=""},containerColor=panel,title={Text("On my way",color=ink)},
                    text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(r.checkpoint.name,color=ink,fontWeight=FontWeight.Bold)
                        Text("Reserve this stop and plan onward after arrival and the task.",color=muted)
                        OutlinedTextField(minutes,{minutes=it.filter(Char::isDigit).take(3)},
                            label={Text("Minutes until arrival")},singleLine=true)
                        Text("${r.checkpoint.service} min task time included.",color=muted,fontSize=12.sp)
                    }},
                    confirmButton={TextButton(enabled=travel!=null && travel in 0..999,onClick={
                        val arrival=epochMillis()+(travel ?: 0)*60_000L
                        val existing=commitment?.takeIf { it.checkpointId==r.checkpoint.id }
                        commitment=Commitment(r.checkpoint.id,arrival,arrival+r.checkpoint.service*60_000L,
                            existing?.route ?: r.estimate.takeIf { it.legs.isNotEmpty() },
                            existing?.from ?: planningOrigin.id)
                        committedRouteError=""
                        forced=null;dialog=""
                    }) { Text("Plan onward",color=lime) }},
                    dismissButton={TextButton(onClick={dialog=""}) {Text("Cancel",color=muted)}})
            }
            "complete" -> completing?.let { p ->
                var earned by remember(p.id) { mutableStateOf("0") }
                val index=live?.points?.indexOfFirst { it.id==p.id } ?: -1
                val simTravel=live?.fromOrigin?.getOrNull(index)?.minutes
                val simCost=(simTravel ?: 0)+p.service+(if(simTravel!=null && simTravel>0) buffer else 0)
                val canSimulate=simTravel!=null && simCost<=simRemaining
                AlertDialog(onDismissRequest={dialog=""},containerColor=panel,
                    title={Text(if(simTime==null) "Complete checkpoint" else "Simulate checkpoint",color=ink)},
                    text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(p.name,color=ink,fontWeight=FontWeight.Bold)
                        if(simTime==null) Text("Check in with the official race tracker first. Confirm the bonus actually earned.",color=muted)
                        else {
                            Text(when {
                                simTravel==null -> "A direct travel estimate is required."
                                !canSimulate -> "This stop exceeds the remaining simulation time."
                                else -> "Advance ${simCost}m including travel, task and buffer."
                            },color=violet)
                        }
                        OutlinedTextField(earned,{earned=it.filter(Char::isDigit).take(4)},label={Text("Bonus earned")},singleLine=true)
                        Text("Base points: ${p.points}",color=muted)
                    }},
                    confirmButton={TextButton(enabled=earned.toIntOrNull() in 0..9999 && (simTime==null || canSimulate),onClick={
                        if(simTime!=null) advanceSimulation(simCost)
                        points=points.map { if(it.id==p.id) it.copy(done=true,bonus=earned.toInt()) else it }
                        if(commitment?.checkpointId==p.id) commitment=null
                        tracking=false;forced=null;origin=Origin(p.station,checkpointStation(p));dialog=""
                    }) {Text("Confirm done",color=lime)}},
                    dismissButton={TextButton(onClick={dialog=""}) {Text("Cancel",color=muted)}})
            }
            "proxySettings" -> TflProxySettingsDialog(tflProxies,useTflProxies,
                onApply={list,enabled -> tflProxies=list;useTflProxies=enabled;dialog="";refresh++},
                onClose={dialog=""})
            "rateTest" -> TflRateTestDialog(key,auth,
                maxOf(testCooldown,api.stats.value.cooldowns.values.maxOrNull() ?: 0L),tflProxies,
                onRunning={testingTfl=it},onCooldown={testCooldown=maxOf(testCooldown,it)},onClose={dialog=""},
                onConfigure={dialog="proxySettings"})
            "checkTfl" -> {
                var result by remember { mutableStateOf("Checking TfL…") }
                LaunchedEffect(key,auth) {
                    result=try {
                        val used=withTimeout(15000) { api.checkConnection() }
                        if(key.isBlank()) "Anonymous connection succeeded (50 requests/minute)."
                        else "TfL accepted the request using ${api.stats.value.active} · ${used.label}. Check the portal for its subscribed quota."
                    } catch(e:TimeoutCancellationException) { "TfL check timed out." }
                    catch(e:CancellationException) { throw e }
                    catch(e:TransitHttpError) {
                        when {
                            e.keyRejected -> "TfL rejected the key. Check the primary or secondary key and active subscription in the TfL portal."
                            e.status==429 -> "TfL throttled the check. Try again after ${e.retryAfterMillis/1000}s."
                            else -> "TfL returned HTTP ${e.status}."
                        }
                    } catch(_:Exception) { "Could not connect to TfL. Check your network." }
                }
                AlertDialog(onDismissRequest={dialog=""},containerColor=panel,title={Text("TfL connection",color=ink)},
                    text={Text(result,color=muted)},
                    confirmButton={TextButton(onClick={dialog=""}) {Text("Close",color=lime)}})
            }
            "key" -> {
                var draft by remember { mutableStateOf(key) }
                var backupDraft by remember { mutableStateOf(backupKey) }
                AlertDialog(onDismissRequest={dialog=""},containerColor=panel,title={Text("TfL API key",color=ink)},
                    text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(draft,{draft=it},label={Text("Primary key")},singleLine=true,
                            visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
                        OutlinedTextField(backupDraft,{backupDraft=it},label={Text("Backup key · optional")},singleLine=true,
                            visualTransformation=androidx.compose.ui.text.input.PasswordVisualTransformation())
                        Text("Backup is tried when the primary is limited, rejected or unavailable. Each key has its own retry delay.",color=muted,fontSize=12.sp)
                        if(backupDraft.isNotBlank() && (draft.isBlank() || draft.trim()==backupDraft.trim()))
                            Text("Enter a different primary key before adding a backup.",color=coral,fontSize=12.sp)
                    }},
                    confirmButton={TextButton(enabled=backupDraft.isBlank() || (draft.isNotBlank() && draft.trim()!=backupDraft.trim()),onClick={key=draft.trim();backupKey=backupDraft.trim();dialog=""}) {Text("Save",color=lime)}},
                    dismissButton={TextButton(onClick={dialog=""}) {Text("Cancel",color=muted)}})
            }
            "settings" -> { LaunchedEffect(Unit) { tab=3;dialog="" } }
            "finish" -> OriginDialog(title="Choose finish",api=api,onDismiss={dialog=""},onChoose={finish=it;dialog=""})
            "csv" -> CsvDialog(api,points.size,onDismiss={dialog=""},onImport={ imported,replace ->
                points=if(replace) imported else (points+imported).take(16)
                dialog=""
            })
            "origin" -> OriginDialog(api=api,onDismiss={dialog=""},onChoose={origin=it;tracking=it.name=="Current location";dialog=""})
            "edit" -> CheckpointDialog(editing,api,onDismiss={dialog=""},onSave={p ->
                points=if(points.any { it.id==p.id }) points.map { if(it.id==p.id) p else it } else (points+p).take(16)
                dialog=""
            },onDelete={id->points=points.filter { it.id!=id };dialog=""})
            "route" -> selected?.let { r ->
                AlertDialog(onDismissRequest={dialog=""},containerColor=panel,title={Text(r.checkpoint.name,color=ink)},
                    text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            StatTile("clock","${r.estimate.minutes}m","Travel",sky,Modifier.weight(1f))
                            StatTile("score","${r.checkpoint.points+r.checkpoint.bonus}","Points",gold,Modifier.weight(1f))
                        }
                        r.estimate.legs.forEachIndexed { i,l ->
                            val c=modeColor(l.mode)
                            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                Column(horizontalAlignment=Alignment.CenterHorizontally) {
                                    Box(Modifier.size(34.dp).background(c.copy(alpha=.15f),RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
                                        Glyph(l.mode,c,20.dp)
                                    }
                                    if(i<r.estimate.legs.lastIndex) Box(Modifier.width(2.dp).height(48.dp).background(c.copy(alpha=.4f)))
                                }
                                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text("${l.mode.replaceFirstChar { it.uppercase() }} · ${l.minutes} min",color=c,fontWeight=FontWeight.Bold)
                                    Text(l.instruction,color=ink,fontSize=14.sp)
                                    if(l.departure.length>=16 && l.arrival.length>=16)
                                        Text("${l.departure.substring(11,16)} → ${l.arrival.substring(11,16)}",color=muted,fontSize=12.sp)
                                    if(l.disrupted) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        Glyph("warning",coral,15.dp)
                                        Text("Disruption",color=coral,fontSize=12.sp,fontWeight=FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        ExternalMapsButton(r.checkpoint)
                        TextButton(onClick={dialog="help"}) {Text("Travel options & shortcuts",color=lime)}
                        if(tightChanges(r.estimate.legs).isNotEmpty()) Text("Tight change · Check live departures in travel options.",color=amber,fontSize=12.sp)
                        Text("Check in using the official race app at the task location.",color=muted,fontSize=12.sp)
                    }},
                    confirmButton={
                        val index=live?.points?.indexOfFirst { it.id==r.checkpoint.id } ?: -1
                        val direct=live?.fromOrigin?.getOrNull(index)
                        if(activeCommitment?.checkpointId!=r.checkpoint.id) TextButton(enabled=simTime==null || (direct!=null && direct.minutes+(if(direct.minutes>0) buffer else 0)<=simRemaining),onClick={
                            if(simTime!=null && direct!=null) advanceSimulation(direct.minutes+(if(direct.minutes>0) buffer else 0))
                            tracking=false;origin=Origin(r.checkpoint.station,checkpointStation(r.checkpoint));dialog=""
                        }) { Text(if(simTime==null) "I am here" else "Simulate arrival",color=lime) }
                    },
                    dismissButton={TextButton(onClick={dialog=""}) { Text("Close",color=muted) }})
            }
            "help" -> selected?.let { r ->
                TravelHelp(r.estimate,selectedFrom,r.checkpoint.station,api,
                    onPrefer={ estimate -> planner.prefer(selectedFrom,r.checkpoint.station,estimate);refresh++ },
                    onClose={dialog="route"})
            }
            "reset" -> AlertDialog(onDismissRequest={dialog=""},containerColor=panel,title={Text("Replace checkpoints?",color=ink)},
                text={Text("Your current checkpoint list and completion status will be replaced.",color=muted)},
                confirmButton={TextButton(onClick={points=demo;dialog=""}) {Text("Replace",color=lime)}},
                dismissButton={TextButton(onClick={dialog=""}) {Text("Cancel",color=muted)}})
        }
    }
}

private fun formatDistance(km:Double):String =
    if(km<1) "${kotlin.math.round(km*1000).toInt()} m"
    else "${kotlin.math.round(km*10).toInt()/10.0} km"

@Composable private fun TransportIcons(estimate:Estimate) {
    val modes=estimate.legs.map { it.mode.lowercase() }.distinct()
    if(modes.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        modes.forEach { mode ->
            val label=when(mode) {
                "walking" -> "Walk"
                "dlr" -> "DLR"
                "elizabeth-line" -> "Elizabeth"
                else -> mode.replaceFirstChar { it.uppercase() }
            }
            val tint=modeColor(mode)
            Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(3.dp)) {
                Glyph(mode,tint,16.dp)
                Text(label,color=tint,fontSize=12.sp,fontWeight=FontWeight.SemiBold,maxLines=1)
            }
        }
    }
}

@Composable private fun HomeStopMenu(
    stop:Recommendation,canCommit:Boolean,canRecord:Boolean,onCommit:()->Unit,onRecord:()->Unit
) {
    var menu by remember { mutableStateOf(false) }
    val uri=androidx.compose.ui.platform.LocalUriHandler.current
    val p=stop.checkpoint
    Box {
        IconButton(onClick={menu=true},modifier=Modifier.size(44.dp).semantics { contentDescription="Checkpoint actions" }) {
            Text("⋮",color=mint,fontSize=24.sp)
        }
        DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
            if(canCommit) DropdownMenuItem(text={Text("On my way")},onClick={menu=false;onCommit()})
            if(canRecord) DropdownMenuItem(text={Text("Record completion")},onClick={menu=false;onRecord()})
            DropdownMenuItem(text={Text("Open in Google Maps")},onClick={
                menu=false
                val pos=StationDistances.position(p.station,p.stationLabel)
                val query=pos?.let { "${it.first},${it.second}" } ?: p.name+", London"
                try { uri.openUri("https://www.google.com/maps/search/?api=1&query="+mapQueryEncode(query)) } catch (_:Exception) {}
            })
        }
    }
}

@Composable private fun CompactCheckpointRow(
    point:Checkpoint, area:String, distance:Double?, onComplete:()->Unit, onEdit:()->Unit
) {
    var menu by remember(point.id) { mutableStateOf(false) }
    val uri=androidx.compose.ui.platform.LocalUriHandler.current
    val pos=StationDistances.position(point.station,point.stationLabel)
    val query=pos?.let { "${it.first},${it.second}" } ?: point.name+", London"
    val distanceText=distance?.let { formatDistance(it) }
    Row(Modifier.fillMaxWidth().padding(start=12.dp,end=4.dp,top=5.dp,bottom=5.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text(point.name,color=if(point.done) muted else ink,fontSize=15.sp,fontWeight=FontWeight.Bold,
                maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Text(listOfNotNull(distanceText,area).joinToString(" · "),color=muted,fontSize=12.sp,
                maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        }
        IconButton(onClick=onComplete,modifier=Modifier.size(44.dp)) {
            Glyph(if(point.done) "route" else "check",mint,19.dp,if(point.done) "Undo completion" else "Record completion")
        }
        Box {
            IconButton(onClick={menu=true},modifier=Modifier.size(44.dp)) {
                Text("⋮",color=muted,fontSize=23.sp)
            }
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                DropdownMenuItem(text={Text("Edit checkpoint")},onClick={menu=false;onEdit()})
                DropdownMenuItem(text={Text("Open in Google Maps")},onClick={
                    menu=false
                    try { uri.openUri("https://www.google.com/maps/search/?api=1&query="+mapQueryEncode(query)) } catch (_:Exception) {}
                })
                Text(" ${point.points+point.bonus} pts · ${point.service} min task ",Modifier.padding(8.dp),
                    color=muted,fontSize=12.sp)
            }
        }
    }
}

@Composable private fun Metric(value:String,caption:String) {
    Column {
        Text(value,color=ink,fontSize=20.sp,fontWeight=FontWeight.Bold)
        Text(caption,color=muted,fontSize=12.sp)
    }
}
private fun checkpointStation(p:Checkpoint)=p.stationLabel.ifBlank { stationName(p.station) }
private fun stationName(id:String)=stations.find { it.id==id }?.name ?: id

@Composable private fun OriginDialog(title:String="Choose origin",api:Transit,onDismiss:()->Unit,onChoose:(Origin)->Unit) {
    var error by remember { mutableStateOf("") }
    var coordinates by remember { mutableStateOf("") }
    val parts=coordinates.split(",").map { it.trim().toDoubleOrNull() }
    val valid=parts.size==2 && parts[0]!=null && parts[1]!=null &&
        parts[0]!! in -90.0..90.0 && parts[1]!! in -180.0..180.0
    AlertDialog(onDismissRequest=onDismiss,containerColor=panel,title={Text(title,color=ink)},
        text={Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("Your location is sent to TfL to plan journeys.",color=muted,fontSize=12.sp)
            LocationAction({onChoose(it)},{error=it})
            if(error.isNotBlank()) Text(error,color=amber)
            OutlinedTextField(coordinates,{coordinates=it},label={Text("Latitude, longitude")},singleLine=true)
            TextButton(enabled=valid,onClick={
                val id="${parts[0]},${parts[1]}"
                onChoose(Origin(id,id))
            }) {Text("Use coordinates",color=lime)}
            StationPicker(api,onChoose)
        }},confirmButton={TextButton(onClick=onDismiss) {Text("Close",color=lime)}})
}
@Composable private fun StationPicker(api:Transit,onChoose:(Origin)->Unit) {
    var query by remember { mutableStateOf("") }
    var found by remember { mutableStateOf(emptyList<Origin>()) }
    var error by remember { mutableStateOf("") }
    val scope=rememberCoroutineScope()
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(query,{query=it},label={Text("Search London stations")},singleLine=true)
        TextButton(enabled=query.length>=2,onClick={
            scope.launch {
                try { found=api.search(query);error=if(found.isEmpty()) "No stations found." else "" }
                catch (_:Exception) {error="Search unavailable. Use a listed station."}
            }
        }) { Text("Search TfL",color=lime) }
        if(error.isNotBlank()) Text(error,color=amber,fontSize=12.sp)
        (if(query.isBlank()) stations else (stations.filter { it.name.contains(query,true) }+found).distinctBy { it.id }).forEach { s ->
            Text(s.name,Modifier.fillMaxWidth().clickable { onChoose(s) }.padding(vertical=8.dp),color=ink)
        }
    }
}

@Composable private fun CheckpointDialog(existing:Checkpoint?,api:Transit,onDismiss:()->Unit,onSave:(Checkpoint)->Unit,onDelete:(String)->Unit) {
    var name by remember { mutableStateOf(existing?.name ?: "") }
    var pts by remember { mutableStateOf(existing?.points?.toString() ?: "30") }
    var bonus by remember { mutableStateOf(existing?.bonus?.toString() ?: "0") }
    var station by remember { mutableStateOf(existing?.station ?: "") }
    var stationLabel by remember { mutableStateOf(existing?.stationLabel ?: "") }
    var picking by remember { mutableStateOf(false) }
    var confirmingDelete by remember { mutableStateOf(false) }
    if(confirmingDelete && existing!=null) {
        AlertDialog(onDismissRequest={confirmingDelete=false},title={Text("Delete checkpoint?")},
            text={Text("Remove ${existing.name} and its recorded completion?")},
            confirmButton={TextButton(onClick={onDelete(existing.id);confirmingDelete=false}) {Text("Delete",color=coral)}},
            dismissButton={TextButton(onClick={confirmingDelete=false}) {Text("Cancel")}})
    }
    var service by remember { mutableStateOf(existing?.service?.toString() ?: "4") }
    var radius by remember { mutableStateOf(existing?.radiusMetres?.toString() ?: "100") }
    AlertDialog(onDismissRequest=onDismiss,containerColor=panel,title={Text(if(existing==null) "Add checkpoint" else "Edit checkpoint",color=ink)},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(name,{name=it},label={Text("Task name")},singleLine=true)
            OutlinedTextField(pts,{pts=it.filter(Char::isDigit).take(4)},label={Text("Base points")},singleLine=true)
            OutlinedTextField(bonus,{bonus=it.filter(Char::isDigit).take(4)},label={Text("Available bonus")},singleLine=true)
            OutlinedTextField(service,{service=it.filter(Char::isDigit).take(2)},label={Text("Task minutes")},singleLine=true)
            OutlinedTextField(radius,{radius=it.filter(Char::isDigit).take(4)},label={Text("Map radius (metres)")},singleLine=true)
            Action(if(station.isBlank()) "Choose station" else stationLabel.ifBlank { stationName(station) },{picking=!picking})
            if(picking) StationPicker(api) {station=it.id;stationLabel=it.name;picking=false}
        }},
        confirmButton={TextButton(enabled=name.isNotBlank() && station.isNotBlank() && pts.toIntOrNull()!=null,onClick={
            onSave(Checkpoint(existing?.id ?: epochMillis().toString(),name.trim(),station,pts.toInt(),bonus.toIntOrNull() ?: 0,existing?.done ?: false,stationLabel,service.toIntOrNull() ?: 4,(radius.toIntOrNull() ?: 100).coerceIn(10,5000)))
        }) {Text("Save",color=lime)}},
        dismissButton={Row {
            if(existing!=null) TextButton(onClick={confirmingDelete=true}) {Text("Delete",color=amber)}
            TextButton(onClick=onDismiss) {Text("Cancel",color=muted)}
        }})
}

private fun locationMoved(old:Origin,next:Origin):Boolean {
    if(old.name!="Current location") return true
    val a=old.id.split(",").map { it.toDoubleOrNull() }
    val b=next.id.split(",").map { it.toDoubleOrNull() }
    if(a.size!=2 || b.size!=2 || a.any { it==null } || b.any { it==null }) return true
    val dy=a[0]!!-b[0]!!
    val dx=(a[1]!!-b[1]!!)*kotlin.math.cos(a[0]!!*kotlin.math.PI/180)
    return dy*dy+dx*dx>0.000004
}

private fun Modifier.selectableTab(selected:Boolean,onClick:()->Unit):Modifier =
    this.semantics { this.selected=selected; role=Role.Tab }.clickable(role=Role.Tab,onClick=onClick)

// Percent-encode UTF-8 for map search URLs, including station names containing & or apostrophes.
private fun mapQueryEncode(value:String):String = buildString {
    val hex="0123456789ABCDEF"
    for(byte in value.encodeToByteArray()) {
        val n=byte.toInt() and 255
        if(n in 65..90 || n in 97..122 || n in 48..57 || n==45 || n==46 || n==95 || n==126)
            append(n.toChar())
        else { append('%');append(hex[n shr 4]);append(hex[n and 15]) }
    }
}

@Composable private fun ExternalMapsButton(p:Checkpoint) {
    val uri=androidx.compose.ui.platform.LocalUriHandler.current
    val coordinate=p.station.split(",").map { it.trim().toDoubleOrNull() }
    val isCoordinate=coordinate.size==2 && coordinate[0]!=null && coordinate[1]!=null &&
        coordinate[0]!! in -90.0..90.0 && coordinate[1]!! in -180.0..180.0
    val query=if(isCoordinate) p.station else {
        val label=checkpointStation(p)
        if(label.startsWith("940") || label.startsWith("HUB")) p.name + ", London"
        else label + ", London"
    }
    val encoded=mapQueryEncode(query)
    var failed by remember(p.id) { mutableStateOf(false) }
    fun open(url:String) {
        try { uri.openUri(url);failed=false } catch (_:Exception) { failed=true }
    }
    Column {
        TextButton(onClick={open("https://www.google.com/maps/search/?api=1&query=$encoded")}) {
            Glyph("pin",mint,17.dp);Spacer(Modifier.width(4.dp));Text("Open in Google Maps",color=lime)
        }
        if(platformName().contains("iOS",ignoreCase=true)) {
            TextButton(onClick={open("https://maps.apple.com/?q=$encoded")}) {Text("Apple Maps",color=lime)}
        }
    }
    if(failed) Text("Could not open maps. Search for $query in your maps app.",color=amber,fontSize=13.sp)
}
