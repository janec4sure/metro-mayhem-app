@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.metromayhem

import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.darwin.NSObject
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

actual val supportsTflProxyTest=true

private class ProxySessionDelegate(private val proxy:TestProxy):NSObject(),NSURLSessionTaskDelegateProtocol {
    var usedProxy=false
        private set

    override fun URLSession(session:NSURLSession,task:NSURLSessionTask,
                            didFinishCollectingMetrics:NSURLSessionTaskMetrics) {
        usedProxy=didFinishCollectingMetrics.transactionMetrics
            .filterIsInstance<NSURLSessionTaskTransactionMetrics>().any { it.isProxyConnection() }
    }
    override fun URLSession(
        session:NSURLSession, task:NSURLSessionTask,
        didReceiveChallenge:NSURLAuthenticationChallenge,
        completionHandler:(NSURLSessionAuthChallengeDisposition,NSURLCredential?)->Unit
    ) {
        val space=didReceiveChallenge.protectionSpace
        if(space.isProxy() && space.host.equals(proxy.host,ignoreCase=true) &&
            didReceiveChallenge.previousFailureCount==0L) {
            completionHandler(NSURLSessionAuthChallengeUseCredential,
                NSURLCredential.create(user=proxy.username,password=proxy.password,
                    persistence=NSURLCredentialPersistence.NSURLCredentialPersistenceForSession))
        } else {
            // Preserve the system's normal TLS certificate validation.
            completionHandler(NSURLSessionAuthChallengePerformDefaultHandling,null)
        }
    }

    override fun URLSession(
        session:NSURLSession, task:NSURLSessionTask,
        willPerformHTTPRedirection:NSHTTPURLResponse, newRequest:NSURLRequest,
        completionHandler:(NSURLRequest?)->Unit
    ) {
        completionHandler(null)
    }
}

actual suspend fun fetchTflViaProxy(url:String,proxy:TestProxy):TflReply =
    suspendCancellableCoroutine { continuation ->
        val target=NSURL.URLWithString(url)
        require(target?.scheme=="https" && target.host=="api.tfl.gov.uk")
        val config=NSURLSessionConfiguration.ephemeralSessionConfiguration()
        config.connectionProxyDictionary=mapOf(
            "HTTPEnable" to 1, "HTTPProxy" to proxy.host, "HTTPPort" to proxy.port,
            "HTTPSEnable" to 1, "HTTPSProxy" to proxy.host, "HTTPSPort" to proxy.port
        )
        config.URLCache=null
        config.requestCachePolicy=NSURLRequestReloadIgnoringLocalCacheData
        config.timeoutIntervalForRequest=20.0
        config.timeoutIntervalForResource=20.0
        val delegate=ProxySessionDelegate(proxy)
        val session=NSURLSession.sessionWithConfiguration(config,delegate,null)
        val task=session.dataTaskWithURL(target) { data,response,error ->
            try {
                val http=response as? NSHTTPURLResponse
                if(error!=null || http==null || data==null || !delegate.usedProxy) {
                    if(continuation.isActive) continuation.resumeWithException(Exception("Proxy request failed"))
                } else {
                    val body=NSString.create(data=data,encoding=NSUTF8StringEncoding)?.toString().orEmpty()
                    val retry=http.allHeaderFields.entries.firstOrNull {
                        it.key.toString().equals("Retry-After",ignoreCase=true)
                    }?.value?.toString()
                    if(continuation.isActive) continuation.resume(TflReply(http.statusCode.toInt(),body,retry))
                }
            } finally { session.finishTasksAndInvalidate() }
        }
        continuation.invokeOnCancellation { task.cancel();session.invalidateAndCancel() }
        task.resume()
    }
