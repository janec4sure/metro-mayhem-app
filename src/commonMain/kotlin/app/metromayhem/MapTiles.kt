package app.metromayhem

import io.ktor.client.HttpClient
import io.ktor.client.request.*
import io.ktor.client.statement.bodyAsBytes
import io.ktor.http.HttpHeaders
import kotlinx.coroutines.*

expect fun readMapCache(key:String):ByteArray?
expect fun writeMapCache(key:String,bytes:ByteArray)

private val mapClient by lazy { HttpClient() }

internal suspend fun loadMapTile(z:Int,x:Int,y:Int):ByteArray? = withContext(Dispatchers.IO) {
    val key=z.toString()+"_"+x+"_"+y
    try {
        val cached=readMapCache(key)
        if(cached!=null && cached.size>8) {
            var expiry=0L
            for(i in 0..7) expiry=expiry or ((cached[i].toLong() and 255L) shl (i*8))
            if(epochMillis()<expiry) return@withContext cached.copyOfRange(8,cached.size)
        }
        val response=mapClient.get("https://tile.openstreetmap.org/"+z+"/"+x+"/"+y+".png") {
            header(HttpHeaders.UserAgent,"MetroMayhem/2.0 (https://github.com/janec4sure/metro-mayhem-app)")
        }
        if(response.status.value !in 200..299) return@withContext null
        val bytes=response.bodyAsBytes()
        val control=response.headers[HttpHeaders.CacheControl].orEmpty()
        if(!control.contains("no-store",ignoreCase=true)) {
            val maxAge=Regex("max-age=(\\d+)",RegexOption.IGNORE_CASE).find(control)?.groupValues?.get(1)?.toLongOrNull()
            val expiry=epochMillis()+(maxAge ?: 604800L).coerceIn(0,31_536_000L)*1000
            val packed=ByteArray(bytes.size+8)
            for(i in 0..7) packed[i]=(expiry ushr (i*8)).toByte()
            bytes.copyInto(packed,8)
            try { writeMapCache(key,packed) } catch (_:Exception) { }
        }
        bytes
    } catch(e:CancellationException) { throw e }
    catch(_:Exception) { null }
}
