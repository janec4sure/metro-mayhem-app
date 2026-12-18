package app.metromayhem

/** Directed, current-time travel snapshot. Index n is the current origin.
 * Unknown or unavailable edges use UNREACHABLE. All durations are whole minutes.
 */
const val UNREACHABLE = 1_000_000
data class Plan(val order: List<Int>, val points: Int, val minutes: Int, val finishMinutes: Int?)

/**
 * Exact subset dynamic programming for a fixed travel snapshot.
 * For each visited subset and last stop, only the earliest arrival is useful.
 * Service time and a per-leg safety margin are included in the deadline.
 * Optional finish costs are indexed by the last stop, with index n for the origin.
 */
fun solveRace(
    travel: Array<IntArray>, rewards: IntArray, service: IntArray, budget: Int,
    buffer: Int = 0, finish: IntArray? = null, reserve: Int = 0, forcedFirst:Int = -1
): Plan {
    val n=rewards.size
    require(n<=16 && service.size==n && travel.size==n+1 && travel.all { it.size==n })
    require(finish==null || finish.size==n+1)
    require(rewards.all { it>=0 } && service.all { it>=0 } && buffer>=0 && reserve>=0)
    val emptyFinish=finish?.get(n)?.takeIf { it < UNREACHABLE }
    val emptyCost=if(finish==null) 0 else (emptyFinish ?: UNREACHABLE) + reserve
    if(n==0 || budget<=0) return Plan(emptyList(),0,0,emptyFinish)
    val count=1 shl n
    val times=IntArray(count*n) { UNREACHABLE }
    val scores=IntArray(count)
    for(mask in 1 until count) {
        val bit=mask and -mask
        val i=bit.countTrailingZeroBits()
        scores[mask]=scores[mask xor bit]+rewards[i]
    }
    fun cost(a:Int,b:Int):Int {
        val t=travel[a][b]
        return if(t>=UNREACHABLE) UNREACHABLE else t + if(t>0) buffer else 0
    }
    for(i in 0 until n) {
        val t=cost(n,i)
        if((forcedFirst<0 || forcedFirst==i) && t<UNREACHABLE) times[(1 shl i)*n+i]=t+service[i]
    }
    var bestMask=0
    var bestLast=-1
    var bestTime=0
    var bestScore=0
    var bestTotal=if(emptyCost<=budget) emptyCost else UNREACHABLE
    var bestFinish:Int?=emptyFinish
    for(mask in 1 until count) {
        var lasts=mask
        while(lasts!=0) {
            val last=lasts.countTrailingZeroBits()
            lasts=lasts and (lasts-1)
            val t=times[mask*n+last]
            if(t>budget || t>=UNREACHABLE) continue
            val end=finish?.get(last)
            val endCost=if(end==null) 0 else if(end>=UNREACHABLE) UNREACHABLE else end + (if(end>0) buffer else 0) + reserve
            val total=t+endCost
            if(total<=budget && (scores[mask]>bestScore || (scores[mask]==bestScore && total<bestTotal))) {
                bestMask=mask;bestLast=last;bestTime=t;bestScore=scores[mask];bestTotal=total;bestFinish=end
            }
            var next=(count-1) xor mask
            while(next!=0) {
                val j=next.countTrailingZeroBits()
                next=next and (next-1)
                val c=cost(last,j)
                if(c>=UNREACHABLE) continue
                val nt=t+c+service[j]
                val idx=(mask or (1 shl j))*n+j
                if(nt<=budget && nt<times[idx]) times[idx]=nt
            }
        }
    }
    if(bestLast<0) return Plan(emptyList(),0,0,emptyFinish)
    val reverse=mutableListOf<Int>()
    var mask=bestMask
    var last=bestLast
    var t=bestTime
    while(mask!=0) {
        reverse.add(last)
        val previous=mask xor (1 shl last)
        if(previous==0) break
        var bits=previous
        var found=-1
        while(bits!=0) {
            val k=bits.countTrailingZeroBits()
            bits=bits and (bits-1)
            val prevTime=times[previous*n+k]
            val edge=cost(k,last)
            if(prevTime<UNREACHABLE && edge<UNREACHABLE && prevTime+edge+service[last]==t) { found=k;break }
        }
        check(found>=0) { "Broken predecessor" }
        last=found;mask=previous;t=times[mask*n+last]
    }
    return Plan(reverse.asReversed(),bestScore,bestTime,bestFinish)
}
