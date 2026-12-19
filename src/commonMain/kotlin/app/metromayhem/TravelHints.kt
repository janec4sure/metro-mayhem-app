package app.metromayhem

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.*
import kotlinx.coroutines.launch

data class WalkLink(val a:Origin,val b:Origin)
/** Nearby entrances worth comparing. Walking durations are requested from TfL. */
val walkLinks=listOf(
    WalkLink(Origin("940GZZLUCGN","Covent Garden"),Origin("940GZZLULSQ","Leicester Square")),
    WalkLink(Origin("940GZZLUBNK","Bank"),Origin("940GZZLUMMT","Monument")),
    WalkLink(Origin("HUBLST","Liverpool Street"),Origin("HUBZMG","Moorgate")),
    WalkLink(Origin("HUBEUS","Euston"),Origin("940GZZLUESQ","Euston Square")),
    WalkLink(Origin("HUBPAD","Paddington"),Origin("940GZZLULGT","Lancaster Gate")),
    WalkLink(Origin("940GZZLUQWY","Queensway"),Origin("940GZZLUBWT","Bayswater")),
    WalkLink(Origin("940GZZLUPCC","Piccadilly Circus"),Origin("940GZZLULSQ","Leicester Square")),
    WalkLink(Origin("940GZZLUOXC","Oxford Circus"),Origin("940GZZLUGPK","Green Park"))
)

fun tightChanges(legs:List<Leg>):List<Leg> {
    fun minute(s:String):Int? {
        if(s.length<16) return null
        val h=s.substring(11,13).toIntOrNull() ?: return null
        val m=s.substring(14,16).toIntOrNull() ?: return null
        return h*60+m
    }
    val result=mutableListOf<Leg>()
    var previous:Leg?=null
    var walking=0
    for(leg in legs) {
        if(leg.mode=="walking") { walking+=leg.minutes;continue }
        val p=previous
        if(p!=null) {
            val a=minute(p.arrival); val d=minute(leg.departure)
            if(a!=null && d!=null) {
                val gap=(d-a+1440)%1440-walking
                if(gap in 0..2) result.add(leg)
            }
        }
        previous=leg;walking=0
    }
    return result
}

suspend fun viaWalk(api:Transit,from:String,to:String,link:WalkLink):Estimate {
    suspend fun segment(a:String,b:String,depart:String=""):Estimate =
        if(a==b) Estimate(0,emptyList()) else api.journey(a,b,depart=depart)
    val before=segment(from,link.a.id)
    val walk=api.journey(link.a.id,link.b.id,true,before.legs.lastOrNull()?.arrival.orEmpty())
    val after=segment(link.b.id,to,walk.legs.lastOrNull()?.arrival.orEmpty())
    return Estimate(before.minutes+walk.minutes+after.minutes,before.legs+walk.legs+after.legs)
}

@Composable fun TravelHelp(
    route:Estimate,from:String,to:String,key:String,auth:TflAuth=TflAuth.SUBSCRIPTION,
    onPrefer:(Estimate)->Unit,onClose:()->Unit
) {
    val api=remember(key,auth) { Transit(key,auth) }
    val scope=rememberCoroutineScope()
    var link by remember { mutableStateOf<WalkLink?>(null) }
    var allLinks by remember { mutableStateOf(false) }
    var comparison by remember { mutableStateOf<Estimate?>(null) }
    var arrivals by remember { mutableStateOf<List<Arrival>?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val tight=remember(route) { tightChanges(route.legs) }
    AlertDialog(onDismissRequest=onClose,title={Text("Travel options")},
        text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("Suggested walking links")
            Text("Compare a street-level connection. Check crossings, station access and your own pace.",style=MaterialTheme.typography.bodySmall)
            if(link==null) {
                val relevant=walkLinks.filter { it.a.id==from || it.b.id==from || it.a.id==to || it.b.id==to ||
                    route.legs.any { leg -> leg.stopId==it.a.id || leg.stopId==it.b.id } }
                if(relevant.isEmpty() && !allLinks) Text("No curated link matches this leg. Browse all links to compare a detour.")
                (if(allLinks) walkLinks else relevant).forEach { pair ->
                    listOf(pair,WalkLink(pair.b,pair.a)).forEach { candidate ->
                        Text("${candidate.a.name} → ${candidate.b.name}",
                            Modifier.fillMaxWidth().clickable { link=candidate;comparison=null;error="" }.padding(vertical=6.dp))
                    }
                }
                if(!allLinks) TextButton(onClick={allLinks=true}) {Text("Browse all walking links")}
            } else {
                val l=link!!
                Text("${l.a.name} → ${l.b.name}")
                TextButton(enabled=!busy,onClick={
                    busy=true;error=""
                    scope.launch {
                        try { comparison=viaWalk(api,from,to,l) }
                        catch (_:Exception) { error="Could not verify this connection with TfL." }
                        finally { busy=false }
                    }
                }) {Text("Compare with TfL")}
                comparison?.let { c ->
                    Text("Via walking link · ${c.minutes} min (current ${route.minutes} min)")
                    c.legs.forEach { Text("${it.mode} · ${it.instruction}",style=MaterialTheme.typography.bodySmall) }
                    if(c.minutes<route.minutes) TextButton(onClick={onPrefer(c);onClose()}) {Text("Use faster estimate")}
                    else Text("Current route is as fast or faster.")
                }
                TextButton(onClick={link=null;comparison=null;error=""}) {Text("All walking links")}
            }
            if(tight.isNotEmpty()) {
                Text("Tight changes",style=MaterialTheme.typography.titleMedium)
                Text("These connections have up to 2 minutes of spare time. Allow for platform access and wait for the next service if needed.")
                tight.distinctBy { it.stopId }.filter { it.stopId.isNotBlank() }.forEach { leg ->
                    TextButton(enabled=!busy,onClick={
                        busy=true
                        scope.launch {
                            try { arrivals=api.arrivals(leg.stopId) }
                            catch (_:Exception) { error="Live departures unavailable." }
                            finally { busy=false }
                        }
                    }) {Text("Check departures · ${leg.stopName}")}
                }
                arrivals?.forEach { Text("${it.line} · ${it.destination} · ${it.seconds/60}m · ${it.platform}",style=MaterialTheme.typography.bodySmall) }
            }
            if(busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if(error.isNotBlank()) Text(error,color=MaterialTheme.colorScheme.error)
            Text("Walking links are estimates. Street conditions and live arrivals can change. Leaving a gateline may affect fares.",style=MaterialTheme.typography.bodySmall)
            val uri=androidx.compose.ui.platform.LocalUriHandler.current
            TextButton(onClick={uri.openUri("https://tfl.gov.uk/cdn/static/cms/documents/walking-tube-map-zones-1-3.pdf")}) {Text("TfL walking map")}
            TextButton(onClick={uri.openUri("https://tfl.gov.uk/corporate/publications-and-reports/out-of-station-interchanges")}) {Text("TfL interchange rules")}
        }},confirmButton={TextButton(onClick=onClose) {Text("Close")}})
}

/** Adds minutes to TfL's local ISO date-time, including midnight and month rollover. */
fun addLocalMinutes(iso:String,minutes:Int):String {
    if(iso.length<16 || minutes<0) return ""
    return try {
        var y=iso.substring(0,4).toInt()
        var m=iso.substring(5,7).toInt()
        var d=iso.substring(8,10).toInt()
        val total=iso.substring(11,13).toInt()*60+iso.substring(14,16).toInt()+minutes
        fun days(year:Int,month:Int)=when(month) {
            2 -> if(year%4==0 && (year%100!=0 || year%400==0)) 29 else 28
            4,6,9,11 -> 30
            else -> 31
        }
        d+=total/1440
        while(d>days(y,m)) {
            d-=days(y,m);m++
            if(m>12) { m=1;y++ }
        }
        fun pad(i:Int)=i.toString().padStart(2,'0')
        "${y}-${pad(m)}-${pad(d)}T${pad((total%1440)/60)}:${pad(total%60)}"
    } catch(_:Exception) { "" }
}
