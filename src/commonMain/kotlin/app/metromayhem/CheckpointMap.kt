package app.metromayhem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.foundation.clickable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.*
import kotlin.math.*

expect fun decodeMapTile(bytes:ByteArray):ImageBitmap?

private data class MapPoint(val point:Checkpoint,val lat:Double,val lon:Double)
private data class TileKey(val z:Int,val x:Int,val y:Int)
private data class TilePosition(val key:TileKey,val left:Float,val top:Float,val size:Float)

private fun project(lat:Double,lon:Double):Offset {
    val s=sin(lat.coerceIn(-85.0511,85.0511)*PI/180)
    return Offset(((lon+180)/360*256).toFloat(),
        ((0.5-ln((1+s)/(1-s))/(4*PI))*256).toFloat())
}

private fun fitMap(points:List<MapPoint>,here:Pair<Double,Double>?,size:IntSize):Pair<Offset,Int> {
    val coords=points.map { project(it.lat,it.lon) }+
        listOfNotNull(here?.let { project(it.first,it.second) })
    if(coords.isEmpty()) return project(51.5074,-0.1278) to 12
    val minX=coords.minOf { it.x };val maxX=coords.maxOf { it.x }
    val minY=coords.minOf { it.y };val maxY=coords.maxOf { it.y }
    val scale=minOf((size.width-60).coerceAtLeast(1)/(maxX-minX).coerceAtLeast(.0001f),
        (size.height-80).coerceAtLeast(1)/(maxY-minY).coerceAtLeast(.0001f))
    return Offset((minX+maxX)/2,(minY+maxY)/2) to floor(log2(scale.toDouble().coerceAtLeast(1.0))).toInt().coerceIn(2,17)
}

@Composable fun CheckpointMap(
    points:List<Checkpoint>,origin:Origin,modifier:Modifier,
    proposed:List<Recommendation> = emptyList(), planOrigin:Origin=origin,
    arrivalMinutes:List<Int> = emptyList(), showPlan:Boolean=true,
    committedRoute:Estimate?=null, committedPoint:Checkpoint?=null,
    trace:List<TraceRequest> = emptyList(), selectedEdges:Set<Pair<String,String>> = emptySet(),
    showDiscarded:Boolean=false,showExplored:Boolean=false
) {
    val markers=remember(points) { points.mapNotNull { p ->
        StationDistances.position(p.station,p.stationLabel)?.let { MapPoint(p,it.first,it.second) }
    } }
    val planned=remember(proposed) { proposed.map { r ->
        StationDistances.position(r.checkpoint.station,r.checkpoint.stationLabel)
    } }
    val planStart=remember(planOrigin) { StationDistances.position(planOrigin.id,planOrigin.name) }
    val density=LocalDensity.current
    val here=remember(origin) { StationDistances.position(origin.id,origin.name) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var centre by remember { mutableStateOf(project(51.5074,-0.1278)) }
    var zoom by remember { mutableDoubleStateOf(12.0) }
    var selected by remember { mutableStateOf<String?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    val images=remember { mutableStateMapOf<TileKey,ImageBitmap>() }
    val failures=remember { mutableStateMapOf<TileKey,Boolean>() }
    fun fit() {
        val extra=if(showPlan) proposed.mapNotNull { r ->
            StationDistances.position(r.checkpoint.station,r.checkpoint.stationLabel)?.let { MapPoint(r.checkpoint,it.first,it.second) }
        } else emptyList()
        val (c,z)=fitMap(markers+extra,if(showPlan) planStart ?: here else here,size)
        centre=c;zoom=z.toDouble()
    }
    // Fit once on entry. Subsequent planner and GPS updates leave the camera alone.
    var fitted by remember { mutableStateOf(false) }
    LaunchedEffect(size) {
        if(!fitted && size.width>0 && size.height>0) {
            fit()
            fitted=true
        }
    }
    val scale=2.0.pow(zoom).toFloat()
    val left=centre.x*scale-size.width/2f
    val top=centre.y*scale-size.height/2f
    fun screen(lat:Double,lon:Double):Offset {
        val p=project(lat,lon)
        return Offset(p.x*scale-left,p.y*scale-top)
    }
    val tileZoom=floor(zoom).toInt().coerceIn(2,19)
    val tileSize=256f*2.0.pow(zoom-tileZoom).toFloat()
    val tiles=remember(tileZoom,tileSize,left,top,size) {
        val result=mutableListOf<TilePosition>()
        if(size.width>0 && size.height>0) {
            val count=1 shl tileZoom
            for(x in floor(left/tileSize).toInt()..floor((left+size.width)/tileSize).toInt())
                for(y in floor(top/tileSize).toInt()..floor((top+size.height)/tileSize).toInt()) {
                    if(x in 0 until count && y in 0 until count)
                        result.add(TilePosition(TileKey(tileZoom,x,y),x*tileSize-left,y*tileSize-top,tileSize))
                }
        }
        result
    }
    val keys=tiles.map { it.key }
    LaunchedEffect(keys) {
        // Retain nearby levels as temporary imagery while sharper tiles load.
        if(images.size>180) images.keys.toList().filter { it !in keys }
            .take(images.size-180).forEach { images.remove(it) }
        failures.keys.toList().filter { it !in keys }.forEach { failures.remove(it) }
    }
    for(key in keys) key(key,retry) {
        LaunchedEffect(key,retry) {
            if(images[key]==null) {
                val bytes=loadMapTile(key.z,key.x,key.y)
                val image=bytes?.let { decodeMapTile(it) }
                if(image!=null) { images[key]=image;failures.remove(key) }
                else failures[key]=true
            }
        }
    }
    Box(modifier.clipToBounds().background(Color(0xffdce5e9))
        .onSizeChanged { size=it }
        .pointerInput(Unit) {
            detectTransformGestures { centroid,pan,gestureZoom,_ ->
                val oldScale=2.0.pow(zoom).toFloat()
                val newZoom=(zoom+log2(gestureZoom.toDouble())).coerceIn(2.0,19.0)
                val newScale=2.0.pow(newZoom).toFloat()
                val midpoint=Offset(size.width/2f,size.height/2f)
                val anchor=centre+(centroid-midpoint)/oldScale
                val next=anchor-(centroid+pan-midpoint)/newScale
                centre=Offset(next.x.coerceIn(0f,256f),next.y.coerceIn(0f,256f))
                zoom=newZoom
            }
        }
        .pointerInput(markers,proposed,showPlan,zoom,centre,size) {
            detectTapGestures { tap ->
                val candidates=if(showPlan) markers+proposed.mapNotNull { r ->
                    StationDistances.position(r.checkpoint.station,r.checkpoint.stationLabel)?.let { MapPoint(r.checkpoint,it.first,it.second) }
                } else markers
                val nearest=candidates.minByOrNull { (screen(it.lat,it.lon)-tap).getDistance() }
                selected=nearest?.takeIf { (screen(it.lat,it.lon)-tap).getDistance()<36.dp.toPx() }?.point?.id
            }
        }) {
        Canvas(Modifier.fillMaxSize()) {
            for(tile in tiles) {
                val at=IntOffset(tile.left.roundToInt(),tile.top.roundToInt())
                val dest=IntSize(((tile.left+tile.size).roundToInt()-at.x).coerceAtLeast(1),
                    ((tile.top+tile.size).roundToInt()-at.y).coerceAtLeast(1))
                val image=images[tile.key]
                if(image!=null) drawImage(image,dstOffset=at,dstSize=dest)
                else {
                    var ancestor=tile.key
                    var fallback:ImageBitmap?=null
                    while(ancestor.z>2 && fallback==null) {
                        ancestor=TileKey(ancestor.z-1,ancestor.x/2,ancestor.y/2)
                        fallback=images[ancestor]
                    }
                    if(fallback!=null) {
                        val subdivisions=1 shl (tile.key.z-ancestor.z)
                        val w=(fallback.width/subdivisions).coerceAtLeast(1)
                        val h=(fallback.height/subdivisions).coerceAtLeast(1)
                        drawImage(fallback,srcOffset=IntOffset((tile.key.x%subdivisions)*w,(tile.key.y%subdivisions)*h),
                            srcSize=IntSize(w,h),dstOffset=at,dstSize=dest)
                    } else drawRect(Color(0xffcbd7dd),Offset(tile.left,tile.top),
                        androidx.compose.ui.geometry.Size(tile.size,tile.size),style=Stroke(1f))
                }
            }
            if(trace.isNotEmpty()) {
                val dash=PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(),5.dp.toPx()))
                for(event in trace) {
                    val chosen=(event.from to event.to) in selectedEdges
                    // The proposed route already renders this connection, including its geometry.
                    val inFlight=event.status=="Requesting"
                    if(!showExplored && !inFlight) continue
                    if(chosen && showPlan && !inFlight) continue
                    val hasChoice=selectedEdges.any { it.first==event.from }
                    if(!showDiscarded && hasChoice && !chosen && !inFlight) continue
                    val a=StationDistances.position(event.from)
                    val b=StationDistances.position(event.to)
                    if(a==null || b==null || a==b) continue
                    val colour=when {
                        inFlight -> Color(0xffe58800)
                        chosen -> Color(0xff006b43)
                        event.status=="Failed" || event.status=="Timed out" -> Color(0xffc33434)
                        else -> Color(0xff7944b5)
                    }
                    drawLine(colour.copy(alpha=if(chosen) 1f else .65f),
                        screen(a.first,a.second),screen(b.first,b.second),
                        strokeWidth=(if(chosen && !inFlight) 4 else 2).dp.toPx(),pathEffect=if(chosen && !inFlight) null else dash)
                    if(!chosen) drawCircle(colour,3.dp.toPx(),screen(b.first,b.second))
                }
            }
            if(showPlan) {
                val dash=PathEffect.dashPathEffect(floatArrayOf(10.dp.toPx(),6.dp.toPx()))
                fun connect(a:Pair<Double,Double>?,b:Pair<Double,Double>?,colour:Color,dashed:Boolean) {
                    if(a==null || b==null || a==b) return
                    drawLine(colour,screen(a.first,a.second),screen(b.first,b.second),
                        strokeWidth=3.dp.toPx(),pathEffect=if(dashed) dash else null)
                }
                fun journey(start:Pair<Double,Double>?,end:Pair<Double,Double>?,estimate:Estimate?) {
                    var cursor=start
                    for(leg in estimate?.legs.orEmpty()) {
                        val path=leg.path
                        if(path.size<2) continue
                        connect(cursor,path.first(),Color(0xff1769bd),true)
                        val colour=when(leg.mode.lowercase()) {
                            "walking" -> Color(0xff007c71)
                            "bus","public-bus","tram" -> Color(0xffa65b00)
                            else -> Color(0xff1769bd)
                        }
                        val line=Path()
                        val first=screen(path.first().first,path.first().second)
                        line.moveTo(first.x,first.y)
                        for(k in 1 until path.size) {
                            val point=screen(path[k].first,path[k].second)
                            line.lineTo(point.x,point.y)
                        }
                        drawPath(line,colour,style=Stroke(3.dp.toPx()))
                        cursor=path.last()
                    }
                    connect(cursor,end,Color(0xff1769bd),true)
                }
                val committedPosition=committedPoint?.let { StationDistances.position(it.station,it.stationLabel) }
                if(committedPoint!=null) {
                    val start=committedRoute?.legs?.firstOrNull { it.path.size>=2 }?.path?.firstOrNull() ?: here
                    journey(start,committedPosition,committedRoute)
                }
                var previous=planStart
                for(i in planned.indices) {
                    journey(previous,planned[i],proposed.getOrNull(i)?.estimate)
                    previous=planned[i]
                }
            }
            for(m in markers) {
                val pos=screen(m.lat,m.lon)
                val metresPerPixel=156543.03392*cos(m.lat*PI/180)/2.0.pow(zoom)
                val radius=(m.point.radiusMetres/metresPerPixel).toFloat()
                val colour=if(m.point.done) Color(0xff687682) else Color(0xff007c71)
                drawCircle(colour.copy(alpha=.18f),radius,pos)
                drawCircle(colour,radius,pos,style=Stroke(2.dp.toPx()))
                drawCircle(Color.White,9.dp.toPx(),pos)
                drawCircle(colour,7.dp.toPx(),pos)
            }
            here?.let {
                val pos=screen(it.first,it.second)
                drawCircle(Color.White,8.dp.toPx(),pos)
                drawCircle(Color(0xff2166e8),6.dp.toPx(),pos)
            }
        }
        if(showPlan) planned.forEachIndexed { index,coord ->
            if(coord!=null) {
                val pos=screen(coord.first,coord.second)
                val diameter=26.dp
                val half=with(density) { diameter.toPx()/2 }
                Box(Modifier.offset { IntOffset((pos.x-half).roundToInt(),(pos.y-half).roundToInt()) }
                    .size(diameter).background(if(index==0) Color(0xff005d53) else Color(0xff1769bd),RoundedCornerShape(50)),
                    contentAlignment=Alignment.Center) {
                    Text("${index+1}",color=Color.White,fontWeight=FontWeight.Bold,fontSize=12.sp)
                }
            }
        }
        Column(Modifier.align(Alignment.TopEnd).padding(8.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            for((label,action) in listOf<Pair<String,()->Unit>>(
                "+" to { zoom=(zoom+1).coerceAtMost(19.0) },
                "−" to { zoom=(zoom-1).coerceAtLeast(2.0) },
                "Fit" to { fit() }
            )) {
                Button(onClick=action,contentPadding=PaddingValues(4.dp),modifier=Modifier.size(42.dp),
                    colors=ButtonDefaults.buttonColors(containerColor=Color.White,contentColor=Color(0xff16303b))) { Text(label) }
            }
        }
        val chosen=markers.find { it.point.id==selected }?.point
            ?: if(showPlan) proposed.find { it.checkpoint.id==selected }?.checkpoint else null
        val stopIndex=if(showPlan) proposed.indexOfFirst { it.checkpoint.id==selected } else -1
        if(chosen!=null) Column(Modifier.align(Alignment.BottomStart).padding(start=8.dp,bottom=26.dp,end=8.dp)
            .background(Color.White,RoundedCornerShape(8.dp)).padding(10.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text((if(stopIndex>=0) "${stopIndex+1}. " else "")+chosen.name,
                    Modifier.weight(1f),color=Color(0xff16303b),fontSize=14.sp,fontWeight=FontWeight.Bold)
                Text("×",Modifier.clickable { selected=null }.padding(horizontal=10.dp,vertical=4.dp),
                    color=Color(0xff16303b),fontSize=22.sp)
            }
            if(stopIndex>=0) {
                val estimate=proposed[stopIndex].estimate
                val modes=estimate.legs.map { it.mode }.distinct().joinToString(" + ") {
                    if(it=="walking") "Walk" else it.replaceFirstChar { c -> c.uppercase() }
                }
                val arrival=arrivalMinutes.getOrNull(stopIndex)?.let { " · ~${it}m to arrival" }.orEmpty()
                Text("${estimate.minutes}m · $modes$arrival",color=Color(0xff16303b),fontSize=12.sp)
            }
            Text("${chosen.radiusMetres} m radius",color=Color(0xff45606c),fontSize=11.sp)
        }
        if(keys.isNotEmpty() && keys.all { failures[it]==true }) {
            Row(Modifier.align(Alignment.BottomStart).padding(start=8.dp,bottom=24.dp).background(Color.White,RoundedCornerShape(6.dp)),
                verticalAlignment=Alignment.CenterVertically) {
                Text("Street map unavailable",Modifier.padding(start=8.dp),color=Color(0xff16303b),fontSize=12.sp)
                TextButton(onClick={ retry++ }) { Text("Retry") }
            }
        }
        val uri=androidx.compose.ui.platform.LocalUriHandler.current
        Text("© OpenStreetMap contributors",Modifier.align(Alignment.BottomEnd).background(Color.White)
            .clickable { try { uri.openUri("https://www.openstreetmap.org/copyright") } catch (_:Exception) {} }.padding(3.dp),
            color=Color(0xff16303b),fontSize=9.sp)
    }
}
