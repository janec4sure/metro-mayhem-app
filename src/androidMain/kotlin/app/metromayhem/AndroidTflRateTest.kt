package app.metromayhem

import java.net.InetSocketAddress
import java.net.Proxy
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl

actual val supportsTflProxyTest=true

actual suspend fun fetchTflViaProxy(url:String,proxy:TestProxy):TflReply =
    suspendCancellableCoroutine { continuation ->
        val target=url.toHttpUrl()
        require(target.scheme=="https" && target.host=="api.tfl.gov.uk")
        val credential=Credentials.basic(proxy.username,proxy.password)
        val client=OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(proxy.host,proxy.port)))
            .proxyAuthenticator { _, response ->
                if(response.request.header("Proxy-Authorization")!=null) null
                else response.request.newBuilder().header("Proxy-Authorization",credential).build()
            }
            .followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(20,java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val call=client.newCall(Request.Builder().url(target).header("Accept","application/json").build())
        fun cleanup() {
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdown()
        }
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object:Callback {
            override fun onFailure(call:Call,e:IOException) {
                if(continuation.isActive) continuation.resumeWithException(IOException("Proxy request failed"))
                cleanup()
            }
            override fun onResponse(call:Call,response:Response) {
                try {
                    val result=response.use { TflReply(it.code,it.body?.string().orEmpty(),it.header("Retry-After")) }
                    if(continuation.isActive) continuation.resume(result)
                } catch(_:Exception) {
                    if(continuation.isActive) continuation.resumeWithException(IOException("Proxy response failed"))
                } finally { cleanup() }
            }
        })
    }
