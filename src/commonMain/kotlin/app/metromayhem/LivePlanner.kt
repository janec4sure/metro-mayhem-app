package app.metromayhem

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Limits anonymous requests to 45/minute, or 450/minute with a subscription. */
private class RateGate(private val limit: Int) {
    private val mutex=Mutex()
    private val sent=mutableListOf<Long>()
    private var blockedUntil=0L
    private var pacedUntil=0L
    fun pacingMillis():Long=(pacedUntil-epochMillis()).coerceAtLeast(0)
    suspend fun backOff(duration:Long) { mutex.withLock { blockedUntil=maxOf(blockedUntil,epochMillis()+duration) } }
    fun cooldownMillis():Long=(blockedUntil-epochMillis()).coerceAtLeast(0)
    suspend fun acquire():Boolean {
        while(true) {
            val wait=mutex.withLock {
                val now=epochMillis()
                sent.removeAll { now-it>=60_000 }
                if(now<blockedUntil) -1L
                else if(sent.size<limit) { sent.add(now); 0L }
                else (60_000-(now-sent.first())).coerceAtLeast(1).also { pacedUntil=now+it }
            }
            if(wait<0L) return false
            if(wait==0L) return true
            delay(wait.coerceAtMost(1000))
        }
    }
}
enum class RouteIssue { KEY_REJECTED, RATE_LIMIT, NO_ROUTE, TIMEOUT, NETWORK, INVALID, SERVER }
fun issueFor(e:Exception):RouteIssue=when(e) {
    is TimeoutCancellationException -> RouteIssue.TIMEOUT
    is NoJourney -> RouteIssue.NO_ROUTE
    is TransitHttpError -> if(e.keyRejected) RouteIssue.KEY_REJECTED else when(e.status) {
        429 -> RouteIssue.RATE_LIMIT
        300,400,404 -> RouteIssue.INVALID
        else -> RouteIssue.SERVER
    }
    else -> RouteIssue.NETWORK
}

data class LivePlan(
    val plan: Plan, val points: List<Checkpoint>, val firstRoute: Estimate?,
    val checked: Int, val total: Int, val failed: Int, val updated: Long, val legs:List<Estimate?>, val fromOrigin:List<Estimate?>, val forecastChecked:Int,
    val issues:Map<RouteIssue,Int> = emptyMap()
)

/** A journey remains usable until the latest time we can leave to board it.
 * Walking-only journeys have no boarding deadline. Missing timestamps get a
 * bounded fallback so an undated estimate cannot live indefinitely.
 */
fun estimateUsableAt(estimate:Estimate, referenceMillis:Long, fetchedAt:Long, nowMillis:Long):Boolean {
    var accessMinutes=0
    for(leg in estimate.legs) {
        if(leg.mode.equals("walking",ignoreCase=true)) {
            accessMinutes+=leg.minutes
            continue
        }
        val board=if(leg.departure.length>=16)
            londonDeadlineMillis(leg.departure.take(19)) ?: londonDeadlineMillis(leg.departure.take(16))
            else null
        if(board!=null) return referenceMillis<=board-accessMinutes*60_000L
        return nowMillis-fetchedAt<300_000L
    }
    return estimate.legs.isNotEmpty()
}

private fun referenceMillis(depart:String):Long {
    val requested=if(depart.length>=16) londonDeadlineMillis(depart.take(16)) else null
    return requested ?: epochMillis()
}

/** Rebase a cached transit duration to the current requested departure.
 * Walking times are durations and do not shrink while the estimate is cached.
 */
private fun rebaseEstimate(estimate:Estimate,reference:Long):Estimate {
    if(estimate.legs.all { it.mode.equals("walking",ignoreCase=true) }) return estimate
    val arrival=estimate.legs.lastOrNull()?.arrival?.takeIf { it.length>=16 }?.let {
        londonDeadlineMillis(it.take(19)) ?: londonDeadlineMillis(it.take(16))
    } ?: return estimate
    return estimate.copy(minutes=((arrival-reference+59999)/60000).toInt().coerceAtLeast(0))
}

data class RequestQueue(val queued:Int=0,val active:Int=0)
data class TraceRequest(val from:String,val to:String,val departure:String,val status:String,val minutes:Int?=null)
data class TraceSelection(val edges:Set<Pair<String,String>>)
/** Builds a directed travel snapshot progressively. Reuses recent inter-stop estimates. */
class LivePlanner(private val api: Transit, keyed: Boolean) {
    private val queueState=MutableStateFlow(RequestQueue())
    val queue=queueState.asStateFlow()
    private val searchState=MutableStateFlow("Idle")
    val searchStatus=searchState.asStateFlow()
    fun pacingMillis()=gate.pacingMillis()
    var onTrace:((TraceRequest)->Unit)?=null
    var onSelection:((TraceSelection)->Unit)?=null
    private val gate=RateGate(if(keyed) 450 else 45)
    private val parallel=Semaphore(6)
    private val preferred=mutableMapOf<Pair<String,String>,Pair<Long,Estimate>>()
    private val cache=mutableMapOf<Triple<String,String,String>,Pair<Long,Estimate>>()
    private data class SearchKey(val origin:String,val points:List<Checkpoint>,val finish:String?,
        val deadline:Long,val buffer:Int,val reserve:Int,val forced:String?,val depart:String,val budget:Int?)
    private data class Progress(val key:SearchKey,val edges:MutableSet<Pair<Int,Int>> = mutableSetOf())
    private var progress:Progress?=null
    private var localEstimateCache:Pair<Pair<List<Checkpoint>,Int>,Array<IntArray>>?=null
    fun cooldownMillis()=gate.cooldownMillis()
    fun invalidate() { cache.clear();preferred.clear();progress=null }
    fun prefer(from:String,to:String,estimate:Estimate) { preferred[from to to]=epochMillis() to estimate }
    private fun cachedRoute(from:String,to:String,depart:String):Estimate? {
        val key=Triple(from,to,depart)
        val hit=cache[key] ?: return null
        val reference=referenceMillis(depart)
        if(estimateUsableAt(hit.second,reference,hit.first,epochMillis())) return rebaseEstimate(hit.second,reference)
        cache.remove(key)
        return null
    }
    private suspend fun route(from:String,to:String, depart:String="", onIssue:(RouteIssue)->Unit={}):Estimate? {
        if(from==to) return Estimate(0,listOf(Leg("walking","At checkpoint station",0)))
        val k=from to to
        val reference=referenceMillis(depart)
        if(depart.isBlank()) preferred[k]?.let {
            if(estimateUsableAt(it.second,reference,it.first,epochMillis())) return rebaseEstimate(it.second,reference)
        }
        cachedRoute(from,to,depart)?.let {
            onTrace?.invoke(TraceRequest(from,to,depart,"Cached",it.minutes))
            return it
        }
        val cacheKey=Triple(from,to,depart)
        queueState.update { it.copy(queued=it.queued+1) }
        var started=false
        return try { parallel.withPermit {
            if(!gate.acquire()) { onIssue(RouteIssue.RATE_LIMIT);return@withPermit null }
            started=true
            queueState.update { it.copy(queued=it.queued-1,active=it.active+1) }
            onTrace?.invoke(TraceRequest(from,to,depart,"Requesting"))
            try {
                var result=withTimeout(25000) { api.journey(from,to,depart=depart) }
                if(walkLinks.any { (it.a.id==from && it.b.id==to) || (it.b.id==from && it.a.id==to) }) {
                    try {
                        if(!gate.acquire()) return@withPermit result
                        val walk=withTimeout(15000) { api.journey(from,to,true,depart) }
                        if(walk.minutes<result.minutes) result=walk
                    } catch(e:TimeoutCancellationException) { }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { }
                }
                cache[cacheKey]=epochMillis() to result
                onTrace?.invoke(TraceRequest(from,to,depart,"Ready",result.minutes))
                result
            } catch(e:TimeoutCancellationException) {
                onTrace?.invoke(TraceRequest(from,to,depart,"Timed out"))
                onIssue(RouteIssue.TIMEOUT);null
            }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if(e is TransitHttpError && e.status==429 && !e.keyRejected) gate.backOff(e.retryAfterMillis)
                onTrace?.invoke(TraceRequest(from,to,depart,"Failed"))
                onIssue(issueFor(e));null
            }
        } } finally {
            queueState.update { if(started) it.copy(active=it.active-1) else it.copy(queued=it.queued-1) }
        }
    }
    suspend fun build(origin:Origin, all:List<Checkpoint>, deadline:Long, buffer:Int,
                      finish:Origin?, reserve:Int, forcedId:String?, simulationTime:String?=null,
                      simulationBudget:Int?=null, startAt:Long?=null, walkingSpeed:Int=48, publish:(LivePlan)->Unit) = coroutineScope {
        searchState.value="Searching · checking starting routes"
        try {
        val points=all.filter { !it.done }.take(16).map {
            it.copy(station=StationNames.resolve(it.station,it.stationLabel))
        }
        val originId=StationNames.resolve(origin.id,origin.name)
        val finishId=finish?.let { StationNames.resolve(it.id,it.name) }
        val n=points.size
        val travel=Array(n+1) { IntArray(n) { UNREACHABLE } }
        val first=arrayOfNulls<Estimate>(n)
        val routes=Array(n) { arrayOfNulls<Estimate>(n) }
        val end=if(finish==null) null else IntArray(n+1) { UNREACHABLE }
        var checked=0
        var failed=0
        var forecastChecked=0
        val issues=mutableMapOf<RouteIssue,Int>()
        val record:(RouteIssue)->Unit={ issue -> issues[issue]=(issues[issue] ?: 0)+1 }
        val departure=simulationTime ?: startAt?.let { londonNow(it) } ?: ""
        val searchKey=SearchKey(originId,points,finishId,deadline,buffer,reserve,forcedId,departure,simulationBudget)
        val savedProgress=progress?.takeIf { it.key==searchKey } ?: Progress(searchKey).also { progress=it }
        // Rehydrate only still-boardable results. A cooldown never clears successful edges.
        for(i in points.indices) {
            val e=if(originId==points[i].station) Estimate(0,listOf(Leg("walking","At checkpoint station",0)))
                else cachedRoute(originId,points[i].station,departure)
            if(e!=null) { first[i]=e;travel[n][i]=e.minutes;checked++ }
        }
        if(end!=null && finishId!=null) {
            for(i in 0..n) {
                val from=if(i==n) originId else points[i].station
                val e=if(from==finishId) Estimate(0,emptyList()) else cachedRoute(from,finishId,departure)
                if(e!=null) { end[i]=e.minutes;checked++ }
            }
        }
        val knownEdges=mutableSetOf<Pair<Int,Int>>()
        for((i,j) in savedProgress.edges.toList()) {
            val from=points[i].station;val to=points[j].station
            val e=if(from==to) Estimate(0,listOf(Leg("walking","At checkpoint station",0)))
                else cachedRoute(from,to,departure)
            if(e!=null) { travel[i][j]=e.minutes;routes[i][j]=e;knownEdges.add(i to j);checked++ }
            else savedProgress.edges.remove(i to j)
        }
        fun availableMinutes():Int=simulationBudget ?: ((deadline-maxOf(epochMillis(),startAt ?: 0L))/60000).toInt().coerceAtLeast(0)
        fun paused():Boolean {
            val reason=when {
                RouteIssue.RATE_LIMIT in issues -> "Paused · TfL rate limit"
                RouteIssue.KEY_REJECTED in issues -> "Paused · TfL rejected key"
                else -> return false
            }
            searchState.value=reason
            return true
        }
        var total=n + minOf(n*(n-1),48) + if(finish==null) 0 else n+1
        suspend fun update():Plan {
            val budget=availableMinutes()
            val matrix=Array(n+1) { travel[it].copyOf() }
            val ends=end?.copyOf()
            val p=withContext(Dispatchers.Default) {
                solveRace(matrix,points.map { it.points+it.bonus }.toIntArray(),
                    points.map { it.service }.toIntArray(),budget,buffer,ends,reserve,points.indexOfFirst { it.id==forcedId })
            }
            val legs=p.order.mapIndexed { index,i -> if(index==0) first[i] else routes[p.order[index-1]][i] }
            onSelection?.invoke(TraceSelection(p.order.mapIndexed { index,i ->
                (if(index==0) originId else points[p.order[index-1]].station) to points[i].station
            }.toSet()))
            publish(LivePlan(p,points,p.order.firstOrNull()?.let { first[it] },checked,total,failed,epochMillis(),legs,first.toList(),forecastChecked,issues.toMap()))
            return p
        }
        for(batch in points.indices.filter { first[it]==null }.chunked(4)) {
            val starts=batch.map { i -> async { route(originId,points[i].station,departure,record) } }.awaitAll()
            batch.forEachIndexed { k,i ->
                checked++
                val e=starts[k]
                if(e==null) failed++ else { first[i]=e;travel[n][i]=e.minutes }
            }
            update()
            if(paused()) return@coroutineScope
        }
        if(end!=null && finish!=null) {
            val sources=points.map { it.station }+originId
            for(batch in sources.indices.filter { end[it]>=UNREACHABLE }.chunked(4)) {
                val ends=batch.map { i -> async { route(sources[i],finishId ?: finish.id,departure,record) } }.awaitAll()
                batch.forEachIndexed { k,i ->
                    checked++
                    val e=ends[k]
                    if(e==null) failed++ else end[i]=e.minutes
                }
                update()
                if(paused()) return@coroutineScope
            }
        }
        update()
        // Explore only edges that appear in promising routes. Failed edges are
        // recorded too, so a missing journey cannot consume the budget repeatedly.
        val attempted=knownEdges.toMutableSet()
        val rewards=points.map { it.points+it.bonus }.toIntArray()
        val service=points.map { it.service }.toIntArray()
        val forced=points.indexOfFirst { it.id==forcedId }
        val localKey=points to walkingSpeed
        val localCosts=localEstimateCache?.takeIf { it.first==localKey }?.second ?: withContext(Dispatchers.Default) {
            val stations=points.map { it.station }
            val rail=LondonRailGraph.estimates(stations)
            val positions=points.map { StationDistances.position(it.station,it.stationLabel) }
            val coordinateRail=LondonRailGraph.coordinateEstimates(positions,walkingSpeed)
            val bus=LondonBusGraph.estimates(positions,walkingSpeed)
            Array(n) { i -> IntArray(n) { j ->
                val a=positions[i]; val b=positions[j]
                // Straight-line distance with a modest street detour factor guides discovery only.
                val walk=if(a!=null && b!=null) {
                    val km=StationDistances.distanceBetween(a,b)
                    if(km<=3.0) kotlin.math.ceil(km*1.25/(walkingSpeed.coerceIn(20,90)/10.0)*60).toInt()
                    else UNREACHABLE
                } else UNREACHABLE
                minOf(rail[i][j],coordinateRail[i][j],walk,bus[i][j])
            } }
        }.also { localEstimateCache=localKey to it }
        val edgeBudget=minOf(n*(n-1),48)
        while(attempted.size<edgeBudget) {
            searchState.value="Searching · candidate links ${attempted.size}/$edgeBudget"
            val budget=availableMinutes()
            val batch=suggestEdges(travel,rewards,service,budget,buffer,end,reserve,forced,
                attempted,minOf(12,edgeBudget-attempted.size),localCosts)
            if(batch.isEmpty()) break
            attempted.addAll(batch)
            val estimates=batch.map { (i,j) ->
                async { route(points[i].station,points[j].station,departure,record) }
            }.awaitAll()
            batch.forEachIndexed { k,(i,j) ->
                checked++
                val e=estimates[k]
                if(e==null) failed++ else {
                    travel[i][j]=e.minutes;routes[i][j]=e
                    savedProgress.edges.add(i to j)
                }
            }
            update()
            if(paused()) return@coroutineScope
        }
        total=checked
        // Verify the chosen sequence in order. Each departure follows the
        // preceding arrival, task and buffer, even when the duration is unchanged.
        val candidate=update()
        if(candidate.order.isEmpty()) {
            searchState.value="Search complete · no feasible verified route"
            return@coroutineScope
        }
        searchState.value="Searching · verifying selected route"
        val verified=mutableListOf<Estimate>()
        val order=mutableListOf<Int>()
        var elapsed=0
        var nextDeparture=departure.ifBlank { londonNow() }
        var previous=-1
        for(i in candidate.order) {
            val estimate=if(previous<0) first[i] else
                route(points[previous].station,points[i].station,nextDeparture,record)
            if(estimate==null) { failed++;break }
            val cost=estimate.minutes+(if(estimate.minutes>0) buffer else 0)+points[i].service
            if(elapsed+cost>availableMinutes()) break
            if(previous>=0) forecastChecked++
            verified.add(estimate)
            order.add(i)
            elapsed+=cost
            val arrival=estimate.legs.lastOrNull()?.arrival.orEmpty()
            nextDeparture=if(arrival.length>=16)
                addLocalMinutes(arrival,points[i].service+buffer)
                else addLocalMinutes(nextDeparture,cost)
            if(nextDeparture.isBlank()) break
            previous=i
        }
        // Never display later legs with timestamps from the initial snapshot.
        val complete=order.size==candidate.order.size
        val finalOrder=if(finish==null) order else if(complete) order else emptyList()
        val finalPlan=Plan(finalOrder,finalOrder.sumOf { points[it].points+points[it].bonus },
            if(finalOrder.isEmpty()) 0 else elapsed,if(complete) candidate.finishMinutes else null)
        onSelection?.invoke(TraceSelection(finalOrder.mapIndexed { index,i ->
            (if(index==0) originId else points[finalOrder[index-1]].station) to points[i].station
        }.toSet()))
        if(!paused()) searchState.value=when {
            !complete -> "Search complete · verification stopped early"
            attempted.size>=edgeBudget && edgeBudget>0 -> "Search complete · candidate limit reached"
            else -> "Search complete · no more suggested links"
        }
        publish(LivePlan(finalPlan,points,finalOrder.firstOrNull()?.let { verified.first() },
            checked,total,failed,epochMillis(),verified.take(finalOrder.size),first.toList(),forecastChecked,issues.toMap()))
        } finally {
            if(searchState.value.startsWith("Searching")) searchState.value="Search stopped"
        }
    }
}
