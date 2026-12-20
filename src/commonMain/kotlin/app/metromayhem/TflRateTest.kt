package app.metromayhem

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.*
import io.ktor.http.URLBuilder
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// Credentials live only in the test dialog and are never included in results.
class TestProxy(val host:String,val port:Int,val username:String,val password:String)
data class ProxyProbe(val status:Int,val retrySeconds:Long=0,val keyRejected:Boolean=false)
expect val supportsTflProxyTest:Boolean
suspend fun probeTflProxy(proxy:TestProxy,key:String,auth:TflAuth,journey:Boolean):ProxyProbe {
    val path=if(journey) "/Journey/JourneyResults/940GZZLUBST/to/940GZZLUWSM" else "/StopPoint/Meta/Modes"
    val url=URLBuilder("https://api.tfl.gov.uk$path").apply {
        parameters.append(if(auth==TflAuth.APP_KEY) "app_key" else "subscription-key",key)
    }.buildString()
    val response=fetchTflViaProxy(url,proxy)
    val body=response.body.take(2048).lowercase()
    val rejected=response.status==401 || response.status==403 ||
        ((body.contains("key") || body.contains("subscription")) &&
            (body.contains("invalid") || body.contains("not valid") || body.contains("rejected")))
    return ProxyProbe(response.status,response.retryAfter?.toLongOrNull() ?: 60L,rejected)
}

fun parseTestProxies(input:String):List<TestProxy>? {
    val lines=input.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
    if(lines.isEmpty() || lines.size>50) return null
    val result=mutableListOf<TestProxy>()
    val seen=mutableSetOf<String>()
    for(line in lines) {
        val parts=line.split(':',limit=4)
        if(parts.size!=4) return null
        val host=parts[0]
        val port=parts[1].toIntOrNull() ?: return null
        if(!host.matches(Regex("[A-Za-z0-9.-]+")) || port !in 1..65535 ||
            parts[2].isBlank() || parts[3].isBlank() || !seen.add("$host:$port")) return null
        result.add(TestProxy(host,port,parts[2],parts[3]))
    }
    return result
}

data class ProbeCount(val ok:Int=0,val limited:Int=0,val failed:Int=0)

@Composable
fun TflRateTestDialog(key:String,auth:TflAuth,cooldownUntil:Long,initialProxies:List<TestProxy>,
                      onRunning:(Boolean)->Unit,onCooldown:(Long)->Unit,onClose:()->Unit) {
    var input by remember { mutableStateOf(formatTestProxies(initialProxies)) }
    var target by remember { mutableIntStateOf(300) }
    var journey by remember { mutableStateOf(false) }
    var running by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var counts by remember { mutableStateOf(emptyMap<Int,ProbeCount>()) }
    var started by remember { mutableLongStateOf(0L) }
    var ended by remember { mutableLongStateOf(0L) }
    var clock by remember { mutableLongStateOf(epochMillis()) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope=rememberCoroutineScope()
    LaunchedEffect(Unit) { while(true) { clock=epochMillis();delay(1000) } }
    val proxies=remember(input) { parseTestProxies(input) }
    val total=counts.values.sumOf { it.ok+it.limited+it.failed }
    val ok=counts.values.sumOf { it.ok }
    val limited=counts.values.sumOf { it.limited }
    val failed=counts.values.sumOf { it.failed }
    val elapsed=if(started==0L) 0L else ((if(ended>0) ended else clock)-started).coerceAtLeast(0)
    val rpm=if(elapsed==0L) 0 else (total*60000L/maxOf(60000L,elapsed)).toInt()
    fun start() {
        val list=proxies ?: return
        counts=emptyMap();status="Running";started=epochMillis();ended=0L;running=true;onRunning(true)
        job=scope.launch {
            try {
                coroutineScope {
                    val permits=Semaphore(4)
                    var stopped=false
                    val workers=mutableListOf<Job>()
                    val interval=60000L/target
                    repeat(target) { index ->
                        if(stopped) return@repeat
                        if(index>0) delay(interval)
                        if(stopped) return@repeat
                        // Bound concurrency without building a backlog or sending a catch-up burst.
                        if(permits.tryAcquire()) {
                            val slot=index%list.size
                            workers+=launch {
                                try {
                                    val response=withTimeout(20000) {
                                        probeTflProxy(list[slot],key,if(auth==TflAuth.APP_KEY) auth else TflAuth.SUBSCRIPTION,journey)
                                    }
                                    val old=counts[slot] ?: ProbeCount()
                                    counts=counts+(slot to when(response.status) {
                                        in 200..299 -> old.copy(ok=old.ok+1)
                                        429 -> if(response.keyRejected) old.copy(failed=old.failed+1) else old.copy(limited=old.limited+1)
                                        else -> old.copy(failed=old.failed+1)
                                    })
                                    if(response.status !in 200..299 && !stopped) {
                                        stopped=true
                                        val current=currentCoroutineContext()[Job]
                                        workers.filter { it!=current }.forEach { it.cancel() }
                                        status=if(response.keyRejected) "Stopped · TfL rejected the key" else "Stopped · HTTP ${response.status}"
                                        if(response.status==429 && !response.keyRejected) {
                                            val until=epochMillis()+response.retrySeconds.coerceIn(1,3600)*1000
                                            onCooldown(until)
                                        }
                                    }
                                } catch(e:TimeoutCancellationException) {
                                    if(!stopped) {
                                        stopped=true
                                        val current=currentCoroutineContext()[Job]
                                        workers.filter { it!=current }.forEach { it.cancel() }
                                        status="Stopped · request timed out"
                                    }
                                } catch(e:CancellationException) { throw e }
                                catch(_:Exception) {
                                    if(!stopped) {
                                        stopped=true
                                        val current=currentCoroutineContext()[Job]
                                        workers.filter { it!=current }.forEach { it.cancel() }
                                        status="Stopped · proxy or network error"
                                    }
                                } finally { permits.release() }
                            }
                        }
                    }
                    workers.joinAll()
                    if(!stopped) status="Completed"
                }
            } catch(e:CancellationException) { status="Stopped" }
            finally { ended=epochMillis();running=false;onRunning(false) }
        }
    }
    AlertDialog(onDismissRequest={ if(!running) onClose() },containerColor=androidx.compose.ui.graphics.Color(0xff192633),
        title={Text("TfL rate-limit test")},
        text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            if(!supportsTflProxyTest) Text("Proxy testing is unavailable on this platform.")
            else {
                Text("Paste the Webshare list as IP:port:username:password, one per line. It is kept only while this dialog is open.")
                OutlinedTextField(input,{input=it},label={Text("Private proxy list")},minLines=2,maxLines=4,
                    visualTransformation=PasswordVisualTransformation(),enabled=!running)
                CsvFileAction({if(!running) input=it},{status=it})
                Text("HTTP proxy credentials are sent to the proxy provider. TfL traffic uses HTTPS.")
                Text(if(proxies==null) "No valid proxy list" else "${proxies.size} proxy endpoints ready")
                Text("Target requests per minute")
                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf(30,100,300).forEach { n ->
                        FilterChip(selected=target==n,onClick={target=n},enabled=!running,label={Text("$n")})
                    }
                }
                Row {
                    FilterChip(selected=!journey,onClick={journey=false},enabled=!running,label={Text("Modes")})
                    Spacer(Modifier.width(6.dp))
                    FilterChip(selected=journey,onClick={journey=true},enabled=!running,label={Text("Journey")})
                }
                Text(if(journey) "Fixed journey from Baker Street to Westminster." else "Lightweight Modes endpoint. Journey limits may differ.")
                Text("One minute maximum request schedule. Stops on the first error or 429. Planning pauses during the test.")
                if(key.isBlank()) Text("Configure a TfL key first.")
                if(cooldownUntil>clock) Text("Cooldown · ${(cooldownUntil-clock+999)/1000}s")
                if(status.isNotBlank()) {
                    Text(status,fontWeight=FontWeight.Bold)
                    Text("$ok successful · $limited limited · $failed other errors")
                    Text("$total responses · $rpm rpm over the last test minute")
                    counts.toSortedMapCompat().forEach { (slot,c) ->
                        Text("Proxy ${slot+1} · ${c.ok} OK · ${c.limited} limited · ${c.failed} errors",fontSize=12.sp)
                    }
                }
            }
        }},
        confirmButton={
            if(running) TextButton(onClick={job?.cancel()}) { Text("Stop") }
            else TextButton(enabled=supportsTflProxyTest && key.isNotBlank() && proxies!=null && cooldownUntil<=clock,
                onClick={start()}) { Text("Run test") }
        },
        dismissButton={TextButton(enabled=!running,onClick=onClose) { Text("Close") }})
}

private fun Map<Int,ProbeCount>.toSortedMapCompat()=entries.sortedBy { it.key }

fun formatTestProxies(proxies:List<TestProxy>) =
    proxies.joinToString("\n") { "${it.host}:${it.port}:${it.username}:${it.password}" }

@Composable
fun TflProxySettingsDialog(proxies:List<TestProxy>,enabled:Boolean,
                           onApply:(List<TestProxy>,Boolean)->Unit,onClose:()->Unit) {
    var input by remember { mutableStateOf(formatTestProxies(proxies)) }
    var error by remember { mutableStateOf("") }
    val parsed=remember(input) { parseTestProxies(input) }
    AlertDialog(onDismissRequest=onClose,containerColor=androidx.compose.ui.graphics.Color(0xff192633),
        title={Text("TfL proxy routing")},
        text={Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(if(enabled) "Proxy routing is enabled for this session." else "Direct connections are enabled.")
            Text("Import your Webshare list or paste IP:port:username:password, one per line.")
            OutlinedTextField(input,{input=it;error=""},label={Text("Private proxy list")},minLines=2,maxLines=4,
                visualTransformation=PasswordVisualTransformation())
            CsvFileAction({input=it;error=""},{error=it})
            Text(if(parsed==null) "No valid proxy list" else "${parsed.size} endpoints ready")
            Text("TfL requests will rotate across these proxies. A 429 pauses all proxy requests. The list stays in memory for this app session.")
            Text("The proxy provider receives proxy credentials and sees the TfL host. TfL traffic remains protected by HTTPS.")
            if(error.isNotBlank()) Text(error)
        }},
        confirmButton={TextButton(enabled=parsed!=null,onClick={onApply(parsed ?: emptyList(),true)}) { Text("Enable proxies") }},
        dismissButton={Row {
            TextButton(onClick={onApply(emptyList(),false)}) { Text("Use direct") }
            TextButton(onClick=onClose) { Text("Cancel") }
        }})
}
