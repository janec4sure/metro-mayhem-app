package app.metromayhem

import kotlin.math.*
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** Approximate directed bus journeys for search ordering. TfL verifies the final legs. */
object LondonBusGraph {
    private data class Stop(val lat:Double,val lon:Double)
    private data class Arc(val to:Int,val seconds:Int,val route:Int)
    private data class Visit(val key:Long,val seconds:Int)
    private class Heap {
        private val items=mutableListOf<Visit>()
        fun add(v:Visit) {
            items.add(v)
            var i=items.lastIndex
            while(i>0) {
                val p=(i-1)/2
                if(items[p].seconds<=v.seconds) break
                items[i]=items[p];i=p
            }
            items[i]=v
        }
        fun pop():Visit? {
            if(items.isEmpty()) return null
            val first=items[0]
            val last=items.removeAt(items.lastIndex)
            if(items.isEmpty()) return first
            var i=0
            while(i*2+1<items.size) {
                var c=i*2+1
                if(c+1<items.size && items[c+1].seconds<items[c].seconds) c++
                if(items[c].seconds>=last.seconds) break
                items[i]=items[c];i=c
            }
            items[i]=last
            return first
        }
    }
    private val stops:List<Stop> by lazy {
        BusGraphData.stopChunks.asSequence().flatMap { it.lineSequence() }.filter { it.isNotBlank() }.map {
            val p=it.split(',')
            Stop(p[0].toInt()/100000.0,p[1].toInt()/100000.0)
        }.toList()
    }
    private val arcs:List<List<Arc>> by lazy {
        val a=List(stops.size) { mutableListOf<Arc>() }
        BusGraphData.edgeChunks.asSequence().flatMap { it.lineSequence() }.filter { it.isNotBlank() }.forEach {
            val p=it.split(',')
            val from=p[0].toInt(); val to=p[1].toInt()
            if(from in a.indices && to in a.indices) a[from].add(Arc(to,p[2].toInt(),p.getOrNull(3)?.toInt() ?: 0))
        }
        a
    }
    // London-sized cells. Search enough neighbouring cells for the access radius.
    private fun cell(lat:Double,lon:Double)=floor(lat*500).toInt() to floor(lon*300).toInt()
    private val grid by lazy { stops.indices.groupBy { cell(stops[it].lat,stops[it].lon) } }
    private fun nearby(lat:Double,lon:Double,metres:Double):List<Pair<Int,Double>> {
        val (x,y)=cell(lat,lon)
        val radius=ceil(metres/150).toInt()+1
        val result=mutableListOf<Pair<Int,Double>>()
        for(i in x-radius..x+radius) for(j in y-radius..y+radius) {
            for(n in grid[i to j].orEmpty()) {
                val s=stops[n]
                val d=StationDistances.distanceBetween(lat to lon,s.lat to s.lon)*1000
                if(d<=metres) result.add(n to d)
            }
        }
        return result
    }
    private fun key(stop:Int,route:Int)=(stop.toLong() shl 32) or ((route+1).toLong() and 0xffffffffL)
    private fun stopOf(key:Long)=(key shr 32).toInt()
    private fun routeOf(key:Long)=((key and 0xffffffffL)-1).toInt()

    private data class Transfer(val node:Int,val metres:Double)
    private val railTransfers:Pair<List<List<Transfer>>,List<List<Transfer>>> by lazy {
        val rail=LondonRailGraph.transferNodes
        val fromRail=List(rail.size) { mutableListOf<Transfer>() }
        val fromBus=List(stops.size) { mutableListOf<Transfer>() }
        rail.forEachIndexed { r,node ->
            val p=node.position ?: return@forEachIndexed
            for((b,d) in nearby(p.first,p.second,400.0)) {
                fromRail[r].add(Transfer(b,d))
                fromBus[b].add(Transfer(r,d))
            }
        }
        fromRail to fromBus
    }

    /** Shared bus/rail search. Transfers use approximate walking distance. */
    suspend fun estimates(positions:List<Pair<Double,Double>?>,walkingSpeed:Int,includeRail:Boolean=true):Array<IntArray> {
        val n=positions.size
        val result=Array(n) { IntArray(n) { UNREACHABLE } }
        if(stops.isEmpty()) return result
        val speed=walkingSpeed.coerceIn(20,90)/10.0/3.6
        fun walkSeconds(metres:Double)=ceil(metres*1.25/speed).toInt()
        val busCount=stops.size
        val rail=if(includeRail) LondonRailGraph.transferNodes else emptyList()
        val railRoute=Int.MAX_VALUE
        val busAccess=positions.map { p -> p?.let { nearby(it.first,it.second,650.0) }.orEmpty() }
        val access=positions.mapIndexed { i,p ->
            val nodes=busAccess[i].toMutableList()
            if(p!=null) rail.forEachIndexed { r,node ->
                val q=node.position ?: return@forEachIndexed
                val d=StationDistances.distanceBetween(p,q)*1000
                if(d<=1000) nodes.add((busCount+r) to d)
            }
            nodes
        }
        // Limit transfers to a short walk between stops. Boarding adds an estimated wait.
        val transfers=mutableMapOf<Int,List<Pair<Int,Double>>>()
        for(i in positions.indices) {
            currentCoroutineContext().ensureActive()
            if(access[i].isEmpty()) continue
            val dist=mutableMapOf<Long,Int>()
            val bestStop=IntArray(busCount+rail.size) { Int.MAX_VALUE }
            val transferred=BooleanArray(busCount+rail.size)
            val heap=Heap()
            fun offer(stop:Int,route:Int,t:Int) {
                if(t>5400) return
                val k=key(stop,route)
                if(t<(dist[k] ?: Int.MAX_VALUE)) { dist[k]=t;heap.add(Visit(k,t)) }
            }
            for((stop,d) in access[i]) offer(stop,-1,walkSeconds(d))
            var visits=0
            while(true) {
                if(++visits%1024==0) currentCoroutineContext().ensureActive()
                val v=heap.pop() ?: break
                if(dist[v.key]!=v.seconds) continue
                val stop=stopOf(v.key); val route=routeOf(v.key)
                if(v.seconds<bestStop[stop]) bestStop[stop]=v.seconds
                if(stop>=busCount) {
                    val r=stop-busCount
                    val board=if(route==railRoute) 0 else 180
                    for((next,minutes) in rail[r].links)
                        offer(busCount+next,railRoute,v.seconds+board+minutes*60)
                    if(route==railRoute && !transferred[stop]) {
                        transferred[stop]=true
                        for(t in railTransfers.first[r]) offer(t.node,-1,v.seconds+walkSeconds(t.metres))
                    }
                } else {
                    for(edge in arcs[stop]) {
                        val wait=if(route==edge.route) 0 else 300
                        offer(edge.to,edge.route,v.seconds+edge.seconds+wait)
                    }
                    if(route>=0 && !transferred[stop]) {
                        transferred[stop]=true
                        val nearbyStops=transfers.getOrPut(stop) {
                            val s=stops[stop]
                            nearby(s.lat,s.lon,180.0).filter { it.first!=stop }
                        }
                        for((other,d) in nearbyStops) offer(other,-1,v.seconds+walkSeconds(d))
                        if(includeRail) for(t in railTransfers.second[stop])
                            offer(busCount+t.node,-1,v.seconds+walkSeconds(t.metres))
                    }
                }
            }
            for(j in positions.indices) if(i!=j) {
                val seconds=access[j].mapNotNull { (stop,d) ->
                    bestStop[stop].takeIf { it!=Int.MAX_VALUE }?.let { it+walkSeconds(d) }
                }.minOrNull()
                if(seconds!=null) result[i][j]=ceil(seconds/60.0).toInt()
            }
        }
        return result
    }
}
