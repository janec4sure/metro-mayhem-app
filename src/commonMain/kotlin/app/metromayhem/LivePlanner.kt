package app.metromayhem

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/** Limits anonymous requests to 45/minute, or 450/minute with a subscription. */
private class RateGate(private val limit: Int) {
    private val mutex=Mutex()
    private val sent=mutableListOf<Long>()
    private var blockedUntil=0L
    suspend fun backOff(duration:Long) { mutex.withLock { blockedUntil=maxOf(blockedUntil,epochMillis()+duration) } }
    fun cooldownMillis():Long=(blockedUntil-epochMillis()).coerceAtLeast(0)
    suspend fun acquire():Boolean {
        while(true) {
            val wait=mutex.withLock {
                val now=epochMillis()
                sent.removeAll { now-it>=60_000 }
                if(now<blockedUntil) -1L
                else if(sent.size<limit) { sent.add(now); 0L }
                else (60_000-(now-sent.first())).coerceAtLeast(1)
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

/** Compare TfL local ISO timestamps at minute precision. Missing times retain TTL protection. */
fun departureValid(estimate:Estimate, reference:String):Boolean {
    val departure=estimate.legs.firstOrNull { it.departure.length>=16 }?.departure?.take(16) ?: return true
    return reference.length<16 || departure>=reference.take(16)
}

/** Builds a directed travel snapshot progressively. Reuses recent inter-stop estimates. */
class LivePlanner(private val api: Transit, keyed: Boolean) {
    private val gate=RateGate(if(keyed) 450 else 45)
    private val parallel=Semaphore(6)
    private val preferred=mutableMapOf<Pair<String,String>,Pair<Long,Estimate>>()
    private val cache=mutableMapOf<Triple<String,String,String>,Pair<Long,Estimate>>()
    fun cooldownMillis()=gate.cooldownMillis()
    fun invalidate() { cache.clear();preferred.clear() }
    fun prefer(from:String,to:String,estimate:Estimate) { preferred[from to to]=epochMillis() to estimate }
    private suspend fun route(from:String,to:String, fresh:Boolean, depart:String="", onIssue:(RouteIssue)->Unit={}):Estimate? {
        if(from==to) return Estimate(0,listOf(Leg("walking","At checkpoint station",0)))
        val k=from to to
        val reference=depart.ifBlank { londonNow() }
        if(depart.isBlank()) preferred[k]?.let {
            if(epochMillis()-it.first<120_000 && departureValid(it.second,reference)) return it.second
        }
        val cacheKey=Triple(from,to,depart)
        val hit=cache[cacheKey]
        // Retry only missing or expired estimates. Origin journeys have a shorter TTL.
        val ttl=if(fresh) 60_000L else 600_000L
        if(hit!=null && epochMillis()-hit.first<ttl && departureValid(hit.second,reference)) return hit.second
        if(hit!=null) cache.remove(cacheKey)
        return parallel.withPermit {
            if(!gate.acquire()) { onIssue(RouteIssue.RATE_LIMIT);return@withPermit null }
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
                result
            } catch(e:TimeoutCancellationException) { onIssue(RouteIssue.TIMEOUT);null }
            catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                if(e is TransitHttpError && e.status==429 && !e.keyRejected) gate.backOff(e.retryAfterMillis)
                onIssue(issueFor(e));null
            }
        }
    }
    suspend fun build(origin:Origin, all:List<Checkpoint>, deadline:Long, buffer:Int,
                      finish:Origin?, reserve:Int, forcedId:String?, simulationTime:String?=null,
                      simulationBudget:Int?=null, publish:(LivePlan)->Unit) = coroutineScope {
        val points=all.filter { !it.done }.take(16)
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
        val departure=simulationTime.orEmpty()
        val total=n + n*(n-1) + if(finish==null) 0 else n+1
        suspend fun update():Plan {
            val budget=simulationBudget ?: ((deadline-epochMillis())/60000).toInt().coerceAtLeast(0)
            val matrix=Array(n+1) { travel[it].copyOf() }
            val ends=end?.copyOf()
            val p=withContext(Dispatchers.Default) {
                solveRace(matrix,points.map { it.points+it.bonus }.toIntArray(),
                    points.map { it.service }.toIntArray(),budget,buffer,ends,reserve,points.indexOfFirst { it.id==forcedId })
            }
            val legs=p.order.mapIndexed { index,i -> if(index==0) first[i] else routes[p.order[index-1]][i] }
            publish(LivePlan(p,points,p.order.firstOrNull()?.let { first[it] },checked,total,failed,epochMillis(),legs,first.toList(),forecastChecked,issues.toMap()))
            return p
        }
        var lastStart=epochMillis()
        for(batch in points.indices.chunked(4)) {
            val starts=batch.map { i -> async { route(origin.id,points[i].station,true,departure,record) } }.awaitAll()
            batch.forEachIndexed { k,i ->
                checked++
                val e=starts[k]
                if(e==null) failed++ else { first[i]=e;travel[n][i]=e.minutes }
            }
            update()
            if(RouteIssue.RATE_LIMIT in issues || RouteIssue.KEY_REJECTED in issues) return@coroutineScope
        }
        if(end!=null && finish!=null) {
            val sources=points.map { it.station }+origin.id
            for(batch in sources.indices.chunked(4)) {
                val ends=batch.map { i -> async { route(sources[i],finish.id,false,departure,record) } }.awaitAll()
                batch.forEachIndexed { k,i ->
                    checked++
                    val e=ends[k]
                    if(e==null) failed++ else end[i]=e.minutes
                }
                update()
                if(RouteIssue.RATE_LIMIT in issues || RouteIssue.KEY_REJECTED in issues) return@coroutineScope
            }
        }
        update()
        val rows=points.indices.sortedByDescending { i ->
            (points[i].points+points[i].bonus).toDouble() / ((first[i]?.minutes ?: UNREACHABLE)+points[i].service+buffer).coerceAtLeast(1)
        }
        // Check nearby onward stops across the whole list first. This gives the
        // planner useful multi-stop options before the full matrix is available.
        fun proximity(a:String,b:String, i:Int,j:Int):Double {
            fun coordinates(id:String)=id.split(",").map { it.trim().toDoubleOrNull() }
            val x=coordinates(a);val y=coordinates(b)
            if(x.size==2 && y.size==2 && x.all { it!=null } && y.all { it!=null }) {
                val dy=x[0]!!-y[0]!!
                val dx=(x[1]!!-y[1]!!)*kotlin.math.cos(x[0]!!*kotlin.math.PI/180)
                return dy*dy+dx*dx
            }
            return kotlin.math.abs((first[i]?.minutes ?: 1000)-(first[j]?.minutes ?: 1000)).toDouble()
        }
        val neighbours=rows.associateWith { i ->
            points.indices.filter { it!=i }.sortedBy { j ->
                proximity(points[i].station,points[j].station,i,j)
            }
        }
        val edges=(0 until (n-1).coerceAtLeast(0)).flatMap { rank ->
            rows.map { i -> i to neighbours.getValue(i)[rank] }
        }
        for(batch in edges.chunked(12)) {
            val estimates=batch.map { (i,j) -> async { route(points[i].station,points[j].station,false,departure,record) } }.awaitAll()
            batch.forEachIndexed { k,(i,j) ->
                checked++
                val e=estimates[k]
                if(e==null) failed++ else { travel[i][j]=e.minutes;routes[i][j]=e }
            }
            if(simulationTime==null && epochMillis()-lastStart>=90_000) {
                val fresh=points.map { p -> async { route(origin.id,p.station,true,departure,record) } }.awaitAll()
                fresh.forEachIndexed { j,e -> first[j]=e;travel[n][j]=e?.minutes ?: UNREACHABLE }
                lastStart=epochMillis()
            }
            update()
            if(RouteIssue.RATE_LIMIT in issues || RouteIssue.KEY_REJECTED in issues) return@coroutineScope
        }
        // Check the next few planned legs at their expected departure times.
        // A slower forecast raises the snapshot cost and triggers a new search.
        val candidate=update()
        var arrival=candidate.order.firstOrNull()?.let { first[it]?.legs?.lastOrNull()?.arrival }.orEmpty()
        var previous=candidate.order.firstOrNull() ?: -1
        var changed=false
        for(i in candidate.order.drop(1).take(3)) {
            if(previous<0 || arrival.length<16) break
            val depart=addLocalMinutes(arrival,points[previous].service+buffer)
            if(depart.isBlank()) break
            val forecast=parallel.withPermit {
                if(!gate.acquire()) { record(RouteIssue.RATE_LIMIT);return@withPermit null }
                try { withTimeout(25000) { api.journey(points[previous].station,points[i].station,depart=depart) } }
                catch(e:TimeoutCancellationException) { record(RouteIssue.TIMEOUT);null }
                catch(e:CancellationException) { throw e }
                catch(e:Exception) {
                    if(e is TransitHttpError && e.status==429 && !e.keyRejected) gate.backOff(e.retryAfterMillis)
                    record(issueFor(e));null
                }
            }
            if(forecast==null) { failed++;break }
            forecastChecked++
            if(forecast.minutes>travel[previous][i]) {
                travel[previous][i]=forecast.minutes
                routes[previous][i]=forecast
                changed=true
            }
            arrival=forecast.legs.lastOrNull()?.arrival.orEmpty()
            previous=i
        }
        if(changed || forecastChecked>0) update()
    }
}
