package app.metromayhem

import io.ktor.client.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.*

data class Checkpoint(val id: String, val name: String, val station: String, val points: Int, val bonus: Int = 0, val done: Boolean = false, val stationLabel: String = "", val service: Int = 4)
data class Leg(val mode: String, val instruction: String, val minutes: Int,
    val departure: String = "", val arrival: String = "", val stopId: String = "", val stopName: String = "", val disrupted:Boolean = false)
data class Arrival(val line:String,val destination:String,val platform:String,val seconds:Int)
data class Estimate(val minutes: Int, val legs: List<Leg>)
data class Origin(val id: String, val name: String)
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

fun saveRace(points: List<Checkpoint>, origin: Origin, deadline: Long, finish: Origin?=null, buffer:Int=2, reserve:Int=10, key:String="", auth:TflAuth=TflAuth.SUBSCRIPTION) {
    writeStore(buildJsonObject {
        put("origin", buildJsonObject { put("id",origin.id); put("name",origin.name) })
        put("deadline",deadline); put("buffer",buffer); put("reserve",reserve); put("key",key); put("auth",auth.name)
        if(finish!=null) put("finish",buildJsonObject { put("id",finish.id); put("name",finish.name) })
        put("points", JsonArray(points.map { p -> buildJsonObject {
            put("id",p.id); put("name",p.name); put("station",p.station); put("points",p.points); put("bonus",p.bonus); put("done",p.done); put("stationLabel",p.stationLabel); put("service",p.service)
        } }))
    }.toString())
}
data class Saved(val points: List<Checkpoint>, val origin: Origin, val deadline: Long, val finish:Origin?=null, val buffer:Int=2, val reserve:Int=10, val key:String="", val auth:TflAuth=TflAuth.SUBSCRIPTION)
fun loadRace(): Saved? = try {
    val root = json.parseToJsonElement(readStore() ?: error("empty")).obj()
    val o = root["origin"].obj()
    Saved(root["points"].arr().map { val p = it.obj()
        Checkpoint(p["id"].str(),p["name"].str(),p["station"].str(),p["points"].num(),p["bonus"].num(),p["done"].str()=="true",p["stationLabel"].str(),p["service"]?.num() ?: 4)
    },Origin(o["id"].str(),o["name"].str()),root["deadline"].str().toLong(),root["finish"]?.obj()?.let { Origin(it["id"].str(),it["name"].str()) },root["buffer"]?.num() ?: 2,root["reserve"]?.num() ?: 10,root["key"].str(),TflAuth.values().firstOrNull { it.name==root["auth"].str() } ?: TflAuth.SUBSCRIPTION)
} catch (_: Exception) { null }

class TransitHttpError(val status:Int, val keyRejected:Boolean=false, val retryAfterMillis:Long=60000):Exception("TfL HTTP $status")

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

class Transit(private val key: String = "", private val mode:TflAuth=TflAuth.SUBSCRIPTION) {
    private val client = HttpClient()
    private val authMutex=Mutex()
    private var resolved:TflAuth?=null
    private fun HttpRequestBuilder.authenticate(auth:TflAuth) {
        if(key.isNotBlank()) parameter(if(auth==TflAuth.APP_KEY) "app_key" else "subscription-key",key)
    }
    private suspend fun probe(auth:TflAuth) {
        val response=client.get("https://api.tfl.gov.uk/StopPoint/Meta/Modes") { authenticate(auth) }
        response.requireTfLSuccess()
    }
    private suspend fun resolveMode():TflAuth {
        if(mode!=TflAuth.AUTOMATIC || key.isBlank()) return if(mode==TflAuth.AUTOMATIC) TflAuth.SUBSCRIPTION else mode
        return authMutex.withLock {
            resolved ?: run {
                val selected=try {
                    probe(TflAuth.SUBSCRIPTION)
                    TflAuth.SUBSCRIPTION
                } catch(e:TransitHttpError) {
                    if(!e.keyRejected) throw e
                    probe(TflAuth.APP_KEY)
                    TflAuth.APP_KEY
                }
                resolved=selected
                selected
            }
        }
    }
    /** Reports the parameter used for this request, without exposing the key. */
    suspend fun checkConnection():TflAuth {
        val auth=resolveMode()
        probe(auth)
        return auth
    }
    suspend fun search(query: String): List<Origin> {
        val auth=resolveMode()
        val response = client.get("https://api.tfl.gov.uk/StopPoint/Search/${query}") {
            parameter("modes","tube,dlr,overground,elizabeth-line")
            authenticate(auth)
        }
        response.requireTfLSuccess()
        return json.parseToJsonElement(response.bodyAsText()).obj()["matches"].arr().mapNotNull {
            val o=it.obj(); val id=o["id"].str(); val name=o["name"].str()
            if(id.isBlank() || name.isBlank()) null else Origin(id,name)
        }.distinctBy { it.id }.take(8)
    }
    suspend fun journey(from: String, to: String, walkingOnly:Boolean=false, depart:String=""): Estimate {
        val auth=resolveMode()
        val response = client.get("https://api.tfl.gov.uk/Journey/JourneyResults/${from}/to/${to}") {
            parameter("mode",if(walkingOnly) "walking" else "tube,dlr,overground,elizabeth-line,bus,tram,walking")
            parameter("journeyPreference","LeastTime")
            if(depart.length>=16) {
                parameter("date",depart.substring(0,10).replace("-",""))
                parameter("time",depart.substring(11,16).replace(":",""))
                parameter("timeIs","Departing")
            }
            authenticate(auth)
        }
        response.requireTfLSuccess()
        val journeys = json.parseToJsonElement(response.bodyAsText()).obj()["journeys"].arr()
        val j = journeys.map { it.obj() }.filter { it["duration"].num()>0 }.minByOrNull { it["duration"].num() } ?: throw NoJourney()
        return Estimate(j["duration"].num(),j["legs"].arr().map { val l=it.obj()
            Leg(l["mode"].obj()["name"].str(),l["instruction"].obj()["summary"].str().ifBlank { "Continue" },l["duration"].num(),
                l["departureTime"].str(),l["arrivalTime"].str(),l["departurePoint"].obj()["naptanId"].str(),
                l["departurePoint"].obj()["commonName"].str(),l["isDisrupted"].str()=="true")
        })
    }
    suspend fun arrivals(stop:String):List<Arrival> {
        val auth=resolveMode()
        val response=client.get("https://api.tfl.gov.uk/StopPoint/$stop/Arrivals") {
            authenticate(auth)
        }
        response.requireTfLSuccess()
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
