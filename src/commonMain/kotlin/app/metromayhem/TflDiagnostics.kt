package app.metromayhem

import io.ktor.client.statement.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

expect fun readTflDiagnostics():String?
expect fun writeTflDiagnostics(value:String)

private const val separator="\n--- TfL diagnostic ---\n"

/** Stores bounded, redacted reports separately from race settings. */
class TflDiagnostics(private val secrets:List<String>) {
    private val state=MutableStateFlow(readTflDiagnostics().orEmpty().split(separator).filter { it.isNotBlank() }.takeLast(20))
    val reports=state.asStateFlow()
    private fun redact(value:String):String {
        var safe=value
        for(secret in secrets.filter { it.isNotBlank() }.sortedByDescending { it.length }) {
            safe=safe.replace(secret,"[redacted]",ignoreCase=true)
            // Query parameters can be URL-encoded when echoed by a server.
            val encoded=secret.encodeURLParameter()
            safe=safe.replace(encoded,"[redacted]",ignoreCase=true)
        }
        safe=safe.replace(Regex("(?i)(subscription-key|app_key|app_id|authorization|api[_-]?key)([\\s\"']*[:=][\\s\"']*)[^&\\s\"'<>]+"),"$1$2[redacted]")
        return safe
    }
    suspend fun record(response:HttpResponse,slot:String,auth:String,endpoint:String,includeBody:Boolean) {
        val headers=listOf("Retry-After","Ocp-Apim-Trace-Location","Ocp-Apim-Subscription-Key",
            "X-RateLimit-Limit","X-RateLimit-Remaining","X-RateLimit-Reset",
            "RateLimit-Limit","RateLimit-Remaining","RateLimit-Reset","apim-request-id","X-Request-Id")
            .filter { it!="Ocp-Apim-Trace-Location" && it!="Ocp-Apim-Subscription-Key" }
            .mapNotNull { name -> response.headers[name]?.let { "$name: $it" } }
        val body=if(includeBody) try { redact(response.bodyAsText()).take(2400) } catch(_:Exception) { "[body unavailable]" } else ""
        val report=redact(buildString {
            append(londonDateTime(epochMillis()).replace('T',' '))
            append(" · $slot · $auth · $endpoint · HTTP ${response.status.value}")
            if(headers.isNotEmpty()) append("\n"+headers.joinToString("\n"))
            if(body.isNotBlank()) append("\n$body")
        })
        val updated=state.updateAndGet { (it+report).takeLast(20) }
        writeTflDiagnostics(updated.joinToString(separator))
    }
    fun clear() { state.value=emptyList();writeTflDiagnostics("") }
}

private fun String.encodeURLParameter():String = buildString {
    for(c in this@encodeURLParameter) {
        if(c.isLetterOrDigit() || c in "-_.~") append(c)
        else {
            val hex=c.toString().encodeToByteArray()
            for(b in hex) append("%"+(b.toInt() and 255).toString(16).padStart(2,'0').uppercase())
        }
    }
}
