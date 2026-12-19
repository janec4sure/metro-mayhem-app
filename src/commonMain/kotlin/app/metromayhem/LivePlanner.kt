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
    suspend fun acquire() {
        while(true) {
            val wait=mutex.withLock {
                val now=epochMillis()
                sent.removeAll { now-it>=60_000 }
                if(sent.size<limit) { sent.add(now); 0L }
                else (60_000-(now-sent.first())).coerceAtLeast(1)
            }
            if(wait==0L) return
            delay(wait)
        }
    }
}
data class LivePlan(
    val plan: Plan, val points: List<Checkpoint>, val firstRoute: Estimate?,
    val checked: Int, val total: Int, val failed: Int, val updated: Long, val legs:List<Estimate?>, val fromOrigin:List<Estimate?>, val forecastChecked:Int
)

/** Builds a directed travel snapshot progressively. Reuses recent inter-stop estimates. */
class LivePlanner(private val api: Transit, keyed: Boolean) {
    private val gate=RateGate(if(keyed) 450 else 45)
    private val parallel=Semaphore(6)
    private val preferred=mutableMapOf<Pair<String,String>,Pair<Long,Estimate>>()
    private val cache=mutableMapOf<Pair<String,String>,Pair<Long,Estimate>>()
    fun invalidate() { cache.clear();preferred.clear() }
    fun prefer(from:String,to:String,estimate:Estimate) { preferred[from to to]=epochMillis() to estimate }
    private suspend fun route(from:String,to:String, fresh:Boolean):Estimate? {
        if(from==to) return Estimate(0,listOf(Leg("walking","At checkpoint station",0)))
        val k=from to to
        preferred[k]?.let { if(epochMillis()-it.first<120_000) return it.second }
        val hit=cache[k]
        if(!fresh && hit!=null && epochMillis()-hit.first<240_000) return hit.second
        return parallel.withPermit {
            gate.acquire()
            try {
                var result=withTimeout(25000) { api.journey(from,to) }
                if(walkLinks.any { (it.a.id==from && it.b.id==to) || (it.b.id==from && it.a.id==to) }) {
                    try {
                        gate.acquire()
                        val walk=withTimeout(15000) { api.journey(from,to,true) }
                        if(walk.minutes<result.minutes) result=walk
                    } catch(e:TimeoutCancellationException) { }
                    catch(e:CancellationException) { throw e }
                    catch(_:Exception) { }
                }
                cache[k]=epochMillis() to result
                result
            } catch(e:TimeoutCancellationException) { null }
            catch(e:CancellationException) { throw e }
            catch(_:Exception) { null }
        }
    }
    suspend fun build(origin:Origin, all:List<Checkpoint>, deadline:Long, buffer:Int,
                      finish:Origin?, reserve:Int, forcedId:String?, publish:(LivePlan)->Unit) = coroutineScope {
        val points=all.filter { !it.done }.take(16)
        val n=points.size
        val travel=Array(n+1) { IntArray(n) { UNREACHABLE } }
        val first=arrayOfNulls<Estimate>(n)
        val routes=Array(n) { arrayOfNulls<Estimate>(n) }
        val end=if(finish==null) null else IntArray(n+1) { UNREACHABLE }
        var checked=0
        var failed=0
        var forecastChecked=0
        val total=n + n*(n-1) + if(finish==null) 0 else n+1
        suspend fun update():Plan {
            val budget=((deadline-epochMillis())/60000).toInt().coerceAtLeast(0)
            val matrix=Array(n+1) { travel[it].copyOf() }
            val ends=end?.copyOf()
            val p=withContext(Dispatchers.Default) {
                solveRace(matrix,points.map { it.points+it.bonus }.toIntArray(),
                    points.map { it.service }.toIntArray(),budget,buffer,ends,reserve,points.indexOfFirst { it.id==forcedId })
            }
            val legs=p.order.mapIndexed { index,i -> if(index==0) first[i] else routes[p.order[index-1]][i] }
            publish(LivePlan(p,points,p.order.firstOrNull()?.let { first[it] },checked,total,failed,epochMillis(),legs,first.toList(),forecastChecked))
            return p
        }
        var lastStart=epochMillis()
        val starts=points.map { p -> async { route(origin.id,p.station,true) } }.awaitAll()
        starts.forEachIndexed { i,e ->
            checked++
            if(e==null) failed++ else { first[i]=e;travel[n][i]=e.minutes }
        }
        if(end!=null && finish!=null) {
            val ends=(points.map { it.station }+origin.id).map { s -> async { route(s,finish.id,false) } }.awaitAll()
            ends.forEachIndexed { i,e -> checked++; if(e==null) failed++ else end[i]=e.minutes }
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
            val estimates=batch.map { (i,j) -> async { route(points[i].station,points[j].station,false) } }.awaitAll()
            batch.forEachIndexed { k,(i,j) ->
                checked++
                val e=estimates[k]
                if(e==null) failed++ else { travel[i][j]=e.minutes;routes[i][j]=e }
            }
            if(epochMillis()-lastStart>=90_000) {
                val fresh=points.map { p -> async { route(origin.id,p.station,true) } }.awaitAll()
                fresh.forEachIndexed { j,e -> first[j]=e;travel[n][j]=e?.minutes ?: UNREACHABLE }
                lastStart=epochMillis()
            }
            update()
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
                gate.acquire()
                try { withTimeout(25000) { api.journey(points[previous].station,points[i].station,depart=depart) } }
                catch(e:TimeoutCancellationException) { null }
                catch(e:CancellationException) { throw e }
                catch(_:Exception) { null }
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
