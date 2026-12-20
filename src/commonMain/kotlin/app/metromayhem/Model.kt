package app.metromayhem

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

data class Checkpoint(val id: String, val name: String, val station: String, val points: Int, val bonus: Int = 0, val done: Boolean = false, val stationLabel: String = "", val service: Int = 4, val radiusMetres:Int = 100)
data class Leg(val mode: String, val instruction: String, val minutes: Int,
    val departure: String = "", val arrival: String = "", val stopId: String = "", val stopName: String = "", val disrupted:Boolean = false, val path:List<Pair<Double,Double>> = emptyList())
data class Arrival(val line:String,val destination:String,val platform:String,val seconds:Int)
data class Estimate(val minutes: Int, val legs: List<Leg>)
data class Origin(val id: String, val name: String)
data class Commitment(val checkpointId:String,val arrivalAt:Long,val readyAt:Long,val route:Estimate?=null,val from:String="")
data class RaceState(val checkpoints: List<Checkpoint>, val origin: Origin, val remaining: Int)
data class Recommendation(val checkpoint: Checkpoint, val estimate: Estimate, val score: Double)

val stations = listOf(
    Origin("940GZZLUWLO","Waterloo"), Origin("940GZZLUBNK","Bank"),
    Origin("940GZZLUKSX","King's Cross St Pancras"), Origin("940GZZLUVIC","Victoria"),
    Origin("940GZZLULVT","Liverpool Street"), Origin("940GZZLUPAC","Paddington"),
    Origin("940GZZLUWST","Westminster"), Origin("940GZZLULNB","London Bridge"),
    Origin("940GZZLUEAC","Elephant & Castle"), Origin("940GZZLUCST","Euston")
)
val demo = listOf(
    Checkpoint("1","Riverside mosaic",stations[6].id, 30, 5),
    Checkpoint("2","City clock face",stations[1].id, 45, 10),
    Checkpoint("3","Station sculpture",stations[4].id, 35),
    Checkpoint("4","Canal marker",stations[5].id, 50),
    Checkpoint("5","Bridge inscription",stations[7].id, 40)
)
expect fun readStore(): String?
expect fun writeStore(value: String)
expect fun epochMillis(): Long
expect fun platformName(): String

private val json = Json { ignoreUnknownKeys = true }
private fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonElement?.num() = (this as? JsonPrimitive)?.intOrNull ?: 0
private fun JsonElement?.obj() = this as? JsonObject ?: JsonObject(emptyMap())
private fun JsonElement?.arr() = this as? JsonArray ?: JsonArray(emptyList())

/** TfL journey paths are JSON arrays of latitude/longitude pairs, encoded as a string. */
internal fun parseJourneyPath(raw:String):List<Pair<Double,Double>> = try {
    val pairs=json.parseToJsonElement(raw) as? JsonArray ?: JsonArray(emptyList())
    pairs.mapNotNull { item ->
        val a=item as? JsonArray ?: return@mapNotNull null
        val lat=(a.getOrNull(0) as? JsonPrimitive)?.doubleOrNull
        val lon=(a.getOrNull(1) as? JsonPrimitive)?.doubleOrNull
        if(lat!=null && lon!=null && lat in -90.0..90.0 && lon in -180.0..180.0) lat to lon else null
    }
} catch (_:Exception) { emptyList() }

private fun estimateJson(e:Estimate):JsonObject=buildJsonObject {
    put("minutes",e.minutes)
    put("legs",JsonArray(e.legs.map { l -> buildJsonObject {
        put("mode",l.mode);put("instruction",l.instruction);put("minutes",l.minutes)
        put("departure",l.departure);put("arrival",l.arrival);put("stopId",l.stopId)
        put("stopName",l.stopName);put("disrupted",l.disrupted)
        put("path",JsonArray(l.path.map { (lat,lon) -> JsonArray(listOf(JsonPrimitive(lat),JsonPrimitive(lon))) }))
    } }))
}
private fun readEstimate(element:JsonElement?):Estimate? {
    if(element !is JsonObject) return null
    val legs=element["legs"].arr().map { item ->
        val l=item.obj()
        Leg(l["mode"].str(),l["instruction"].str(),l["minutes"].num(),l["departure"].str(),
            l["arrival"].str(),l["stopId"].str(),l["stopName"].str(),l["disrupted"].str()=="true",
            parseJourneyPath(l["path"]?.toString().orEmpty()))
    }
    return if(legs.isEmpty()) null else Estimate(element["minutes"].num(),legs)
}

fun saveRace(points: List<Checkpoint>, origin: Origin, deadline: Long, finish: Origin?=null, buffer:Int=2, reserve:Int=10, key:String="", auth:TflAuth=TflAuth.SUBSCRIPTION, backupKey:String="", commitment:Commitment?=null, walkingSpeed:Int=48, geekMode:Boolean=false) {
    writeStore(buildJsonObject {
        put("origin", buildJsonObject { put("id",origin.id); put("name",origin.name) })
        put("geekMode",geekMode); put("walkingSpeed",walkingSpeed); put("deadline",deadline); put("buffer",buffer); put("reserve",reserve); put("key",key); put("auth",auth.name); put("backupKey",backupKey)
        if(commitment!=null) put("commitment",buildJsonObject {
            put("checkpointId",commitment.checkpointId);put("arrivalAt",commitment.arrivalAt);put("readyAt",commitment.readyAt)
            put("from",commitment.from)
            commitment.route?.let { put("route",estimateJson(it)) }
        })
        if(finish!=null) put("finish",buildJsonObject { put("id",finish.id); put("name",finish.name) })
        put("points", JsonArray(points.map { p -> buildJsonObject {
            put("id",p.id); put("name",p.name); put("station",p.station); put("points",p.points); put("bonus",p.bonus); put("done",p.done); put("stationLabel",p.stationLabel); put("service",p.service); put("radiusMetres",p.radiusMetres)
        } }))
    }.toString())
}
data class Saved(val points: List<Checkpoint>, val origin: Origin, val deadline: Long, val finish:Origin?=null, val buffer:Int=2, val reserve:Int=10, val key:String="", val auth:TflAuth=TflAuth.SUBSCRIPTION, val backupKey:String="", val commitment:Commitment?=null, val walkingSpeed:Int=48, val geekMode:Boolean=false)
fun loadRace(): Saved? = try {
    val root = json.parseToJsonElement(readStore() ?: error("empty")).obj()
    val o = root["origin"].obj()
    Saved(root["points"].arr().map { val p = it.obj()
        Checkpoint(p["id"].str(),p["name"].str(),p["station"].str(),p["points"].num(),p["bonus"].num(),p["done"].str()=="true",p["stationLabel"].str(),p["service"]?.num() ?: 4,(p["radiusMetres"]?.num() ?: 100).coerceIn(10,5000))
    },Origin(o["id"].str(),o["name"].str()),root["deadline"].str().toLong(),root["finish"]?.obj()?.let { Origin(it["id"].str(),it["name"].str()) },root["buffer"]?.num() ?: 2,root["reserve"]?.num() ?: 10,root["key"].str(),TflAuth.values().firstOrNull { it.name==root["auth"].str() } ?: TflAuth.SUBSCRIPTION,root["backupKey"].str(),root["commitment"]?.obj()?.let {
        val id=it["checkpointId"].str()
        val arrival=it["arrivalAt"].str().toLongOrNull()
        val ready=it["readyAt"].str().toLongOrNull()
        if(id.isNotBlank() && arrival!=null && ready!=null && ready>=arrival) Commitment(id,arrival,ready,readEstimate(it["route"]),it["from"].str()) else null
    },(root["walkingSpeed"]?.num() ?: 48).coerceIn(20,90),root["geekMode"].str()=="true")
} catch (_: Exception) { null }

class TransitHttpError(val status:Int, val keyRejected:Boolean=false, val retryAfterMillis:Long=60000, val keyLabel:String=""):Exception("TfL HTTP $status")

// TfL can return 429 for an invalid app key. Inspect the response without retaining
// or displaying its body, which may contain credential details.
private suspend fun HttpResponse.requireTfLSuccess() {
    if(status.value in 200..299) return
    val body=bodyAsText().lowercase()
    val rejected=status.value==401 || status.value==403 ||
        ((body.contains("key") || body.contains("subscription")) &&
            (body.contains("invalid") || body.contains("not valid") || body.contains("not found") || body.contains("rejected")))
    val retrySeconds=headers["Retry-After"]?.toLongOrNull()?.coerceIn(1,3600) ?: 60L
    throw TransitHttpError(status.value,rejected,retrySeconds*1000)
}
class NoJourney:Exception("TfL returned no journeys")

enum class TflAuth(val label:String) {
    SUBSCRIPTION("Subscription key"),
    APP_KEY("App key"),
    AUTOMATIC("Automatic")
}

data class RequestCount(val success:Int=0,val limited:Int=0,val otherErrors:Int=0) {
    fun plus(ok:Boolean,limited:Boolean)=RequestCount(success+if(ok) 1 else 0,
        this.limited+if(limited) 1 else 0,otherErrors+if(!ok && !limited) 1 else 0)
}
data class RequestEvent(val at:Long,val slot:String,val ok:Boolean,val limited:Boolean)
data class ConnectionEvent(val at:Long,val message:String)
data class ConnectionStats(
    val active:String="Primary", val totals:Map<String,RequestCount> = emptyMap(),
    val recent:List<RequestEvent> = emptyList(), val activity:List<ConnectionEvent> = emptyList(),
    val cooldowns:Map<String,Long> = emptyMap(), val limitedKey:String=""
)

/** One connection is shared by planning, search and route details for the app session. */
class Transit(private val key:String="",private val mode:TflAuth=TflAuth.SUBSCRIPTION,private val backup:String="") {
    private val client=HttpClient()
    val diagnostics=TflDiagnostics(listOf(key,backup,"metro-invalid-control-key"))
    private val authMutex=Mutex()
    private var resolved:TflAuth?=null
    private val mutableStats=MutableStateFlow(ConnectionStats(active=if(key.isBlank()) "Anonymous" else "Primary"))
    val stats:StateFlow<ConnectionStats> = mutableStats.asStateFlow()
    private fun event(message:String) {
        val item=ConnectionEvent(epochMillis(),message)
        mutableStats.update { it.copy(activity=(it.activity+item).takeLast(30)) }
    }
    private fun count(slot:String,ok:Boolean,limited:Boolean) {
        val now=epochMillis()
        mutableStats.update { s ->
            s.copy(totals=s.totals+(slot to (s.totals[slot] ?: RequestCount()).plus(ok,limited)),
                recent=s.recent.filter { now-it.at<900_000 }+RequestEvent(now,slot,ok,limited))
        }
    }
    private fun HttpRequestBuilder.authenticate(secret:String,auth:TflAuth) {
        if(secret.isNotBlank()) parameter(if(auth==TflAuth.APP_KEY) "app_key" else "subscription-key",secret)
    }
    private suspend fun send(url:String,slot:String,secret:String,auth:TflAuth,
                             block:HttpRequestBuilder.()->Unit):HttpResponse {
        val state=stats.value
        val remaining=(state.cooldowns[slot] ?: 0)-epochMillis()
        if(remaining>0) throw TransitHttpError(429,false,remaining,slot)
        val response=try {
            client.get(url) { authenticate(secret,auth);block() }
        } catch(e:CancellationException) { throw e }
        catch(e:Exception) { count(slot,false,false);throw e }
        try {
            if(response.status.value !in 200..299) diagnostics.record(response,slot,auth.label,endpointKind(url),true)
            response.requireTfLSuccess()
            count(slot,true,false)
            return response
        } catch(e:TransitHttpError) {
            val limited=e.status==429 && !e.keyRejected
            count(slot,false,limited)
            if(limited) {
                val until=epochMillis()+e.retryAfterMillis
                mutableStats.update { it.copy(cooldowns=it.cooldowns+(slot to maxOf(it.cooldowns[slot] ?: 0,until)),limitedKey=slot) }
                event("Rate limited · $slot")
            }
            throw TransitHttpError(e.status,e.keyRejected,e.retryAfterMillis,slot)
        }
    }
    private fun endpointKind(url:String)=when {
        url.contains("/Journey/") -> "Journey"
        url.contains("/Arrivals") -> "Arrivals"
        url.contains("/Search/") -> "Search"
        else -> "Connection check"
    }

    /** Explicit diagnostic controls. Never falls back to another key or retries. */
    suspend fun compareAuthentication():String {
        if(key.isBlank()) return "Configure a primary key first."
        val auth=if(mode==TflAuth.APP_KEY) TflAuth.APP_KEY else TflAuth.SUBSCRIPTION
        val cooldown=(stats.value.cooldowns["Primary"] ?: 0)-epochMillis()
        if(cooldown>0) return "Primary cooldown is still active. Try again in ${(cooldown+999)/1000}s."
        val results=mutableListOf<String>()
        val probes=listOf(Triple("Anonymous control","",auth),
            Triple("Configured key",key,auth),Triple("Invalid-key control","metro-invalid-control-key",auth))
        for((label,secret,method) in probes) {
            try {
                val response=client.get("https://api.tfl.gov.uk/StopPoint/Meta/Modes") { authenticate(secret,method) }
                diagnostics.record(response,label,if(secret.isBlank()) "No key" else method.label,"Authentication comparison",true)
                results.add("$label · HTTP ${response.status.value}")
                if(response.status.value==429) break
            } catch(e:CancellationException) { throw e }
            catch(_:Exception) { results.add("$label · Network error");break }
        }
        return results.joinToString("\n")
    }
    private suspend fun probe(auth:TflAuth) {
        send("https://api.tfl.gov.uk/StopPoint/Meta/Modes",if(key.isBlank()) "Anonymous" else "Primary",key,auth) {}
    }
    private suspend fun resolveMode():TflAuth {
        if(mode!=TflAuth.AUTOMATIC || key.isBlank()) return if(mode==TflAuth.AUTOMATIC) TflAuth.SUBSCRIPTION else mode
        return authMutex.withLock {
            resolved ?: run {
                val selected=try { probe(TflAuth.SUBSCRIPTION);TflAuth.SUBSCRIPTION }
                catch(e:TransitHttpError) {
                    if(e.status==429 && !e.keyRejected && backup.isNotBlank()) TflAuth.SUBSCRIPTION
                    else {
                        if(!e.keyRejected) throw e
                        try { probe(TflAuth.APP_KEY);TflAuth.APP_KEY }
                        catch(other:TransitHttpError) {
                            if(other.status==429 && !other.keyRejected && backup.isNotBlank()) TflAuth.APP_KEY
                            else {
                                if(!other.keyRejected) throw other
                                // Let the normal request path try an authorised backup.
                                TflAuth.SUBSCRIPTION
                            }
                        }
                    }
                }
                resolved=selected
                selected
            }
        }
    }
    fun retryPrimary() {
        if(stats.value.active=="Backup") switchTo("Primary","requested in Settings")
    }
    private fun switchTo(slot:String,reason:String) {
        if(stats.value.active!=slot) {
            mutableStats.update { it.copy(active=slot) }
            event("Switched to $slot · $reason")
        }
    }
    private suspend fun request(url:String,block:HttpRequestBuilder.()->Unit={}):HttpResponse {
        val auth=resolveMode()
        val primary=if(key.isBlank()) "Anonymous" else "Primary"
        val hasBackup=key.isNotBlank() && backup.isNotBlank()
        val state=stats.value
        val now=epochMillis()
        // Return to the primary after its rate-limit window, while keeping other
        // failovers sticky until the user requests a retry or the backup fails.
        val primaryReadyAfterLimit=state.cooldowns[primary]?.let { it<=now }==true
        val preferBackup=hasBackup && state.active=="Backup" && !primaryReadyAfterLimit
        if(primaryReadyAfterLimit) mutableStats.update { it.copy(cooldowns=it.cooldowns-primary) }
        val slots=if(!hasBackup) listOf(primary) else if(preferBackup) listOf("Backup",primary)
            else listOf(primary,"Backup")
        var last:Exception?=null
        var reason="primary unavailable"
        for(slot in slots) {
            try {
                val response=send(url,slot,if(slot=="Backup") backup else key,auth,block)
                if(stats.value.active!=slot) {
                    val why=if(slot==primary && primaryReadyAfterLimit) "primary cooldown ended"
                        else reason
                    switchTo(slot,why)
                }
                return response
            } catch(e:CancellationException) { throw e }
            catch(e:Exception) {
                last=e
                val retryable=e !is TransitHttpError || e.keyRejected || e.status==429 || e.status>=500
                if(!retryable) throw e
                reason=when {
                    e is TransitHttpError && e.keyRejected -> "$slot key rejected"
                    e is TransitHttpError && e.status==429 -> "$slot rate limited"
                    else -> "$slot unavailable"
                }
            }
        }
        // If every configured key is cooling down, resume when the first is ready.
        val current=stats.value
        val earliest=slots.mapNotNull { slot -> current.cooldowns[slot]?.let { slot to it } }
            .filter { it.second>epochMillis() }.minByOrNull { it.second }
        if(earliest!=null && slots.all { (current.cooldowns[it] ?: 0)>epochMillis() }) {
            mutableStats.update { it.copy(limitedKey=earliest.first) }
            throw TransitHttpError(429,false,(earliest.second-epochMillis()).coerceAtLeast(1),earliest.first)
        }
        throw last ?: IllegalStateException("No TfL key available")
    }
    suspend fun checkConnection():TflAuth {
        val auth=resolveMode()
        request("https://api.tfl.gov.uk/StopPoint/Meta/Modes")
        return auth
    }
    suspend fun search(query: String): List<Origin> {
        val response = request("https://api.tfl.gov.uk/StopPoint/Search/${query}") {
            parameter("modes","tube,dlr,overground,elizabeth-line")
        }
        return json.parseToJsonElement(response.bodyAsText()).obj()["matches"].arr().mapNotNull {
            val o=it.obj(); val id=o["id"].str(); val name=o["name"].str()
            if(id.isBlank() || name.isBlank()) null else Origin(id,name)
        }.distinctBy { it.id }.take(8)
    }
    suspend fun journey(from: String, to: String, walkingOnly:Boolean=false, depart:String=""): Estimate {
        val response = request("https://api.tfl.gov.uk/Journey/JourneyResults/${from}/to/${to}") {
            parameter("mode",if(walkingOnly) "walking" else "tube,dlr,overground,elizabeth-line,bus,tram,walking")
            parameter("journeyPreference","LeastTime")
            if(depart.length>=16) {
                parameter("date",depart.substring(0,10).replace("-",""))
                parameter("time",depart.substring(11,16).replace(":",""))
                parameter("timeIs","Departing")
            }
        }
        val journeys = json.parseToJsonElement(response.bodyAsText()).obj()["journeys"].arr()
        val j = journeys.map { it.obj() }.filter { it["duration"].num()>0 }.minByOrNull { it["duration"].num() } ?: throw NoJourney()
        return Estimate(j["duration"].num(),j["legs"].arr().map { val l=it.obj()
            Leg(l["mode"].obj()["name"].str(),l["instruction"].obj()["summary"].str().ifBlank { "Continue" },l["duration"].num(),
                l["departureTime"].str(),l["arrivalTime"].str(),l["departurePoint"].obj()["naptanId"].str(),
                l["departurePoint"].obj()["commonName"].str(),l["isDisrupted"].str()=="true",
                parseJourneyPath(l["path"].obj()["lineString"].str()))
        })
    }
    suspend fun arrivals(stop:String):List<Arrival> {
        val response=request("https://api.tfl.gov.uk/StopPoint/$stop/Arrivals") {
        }
        return json.parseToJsonElement(response.bodyAsText()).arr().map {
            val a=it.obj()
            Arrival(a["lineName"].str(),a["destinationName"].str(),a["platformName"].str(),a["timeToStation"].num())
        }.sortedBy { it.seconds }.take(8)
    }
    suspend fun recommend(origin: Origin, points: List<Checkpoint>): Pair<List<Recommendation>,Int> = coroutineScope {
        val results = points.filter { !it.done }.map { p -> async {
            try {
                val e = if (origin.id == p.station) Estimate(1,listOf(Leg("walking","At checkpoint station",1))) else journey(origin.id,p.station)
                Recommendation(p,e,(p.points+p.bonus).toDouble()/e.minutes.coerceAtLeast(1))
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
        } }.awaitAll()
        results.filterNotNull().sortedByDescending { it.score } to results.count { it == null }
    }
}
