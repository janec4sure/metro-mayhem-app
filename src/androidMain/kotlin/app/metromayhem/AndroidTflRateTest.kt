package app.metromayhem

import java.net.InetSocketAddress
import java.net.Proxy
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.*

actual val supportsTflProxyTest=true

actual suspend fun probeTflProxy(proxy:TestProxy,key:String,auth:TflAuth,journey:Boolean):ProxyProbe =
    suspendCancellableCoroutine { continuation ->
        val credential=Credentials.basic(proxy.username,proxy.password)
        val client=OkHttpClient.Builder()
            .proxy(Proxy(Proxy.Type.HTTP,InetSocketAddress.createUnresolved(proxy.host,proxy.port)))
            .proxyAuthenticator { _, response ->
                if(response.request.header("Proxy-Authorization")!=null) null
                else response.request.newBuilder().header("Proxy-Authorization",credential).build()
            }
            .followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false)
            .callTimeout(18,java.util.concurrent.TimeUnit.SECONDS)
            .build()
        val url=HttpUrl.Builder().scheme("https").host("api.tfl.gov.uk")
        if(journey) {
            listOf("Journey","JourneyResults","940GZZLUBST","to","940GZZLUWSM").forEach { url.addPathSegment(it) }
        } else {
            listOf("StopPoint","Meta","Modes").forEach { url.addPathSegment(it) }
        }
        url.addQueryParameter(if(auth==TflAuth.APP_KEY) "app_key" else "subscription-key",key)
        val call=client.newCall(Request.Builder().url(url.build()).header("Accept","application/json").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object:Callback {
            override fun onFailure(call:Call,e:IOException) {
                if(continuation.isActive) continuation.resumeWithException(IOException("Proxy request failed"))
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
            }
            override fun onResponse(call:Call,response:Response) {
                response.use {
                    val body=if(it.code==429 || it.code==401 || it.code==403) it.peekBody(2048).string().lowercase() else ""
                    val rejected=it.code==401 || it.code==403 ||
                        ((body.contains("key") || body.contains("subscription")) &&
                            (body.contains("invalid") || body.contains("not valid") || body.contains("rejected")))
                    val result=ProxyProbe(it.code,it.header("Retry-After")?.toLongOrNull() ?: 60L,rejected)
                    if(continuation.isActive) continuation.resume(result)
                }
                client.connectionPool.evictAll()
                client.dispatcher.executorService.shutdown()
            }
        })
    }
