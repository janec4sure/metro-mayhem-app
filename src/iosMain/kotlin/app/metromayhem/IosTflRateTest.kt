package app.metromayhem

// Darwin's HTTP proxy engine does not support HTTPS CONNECT in Ktor.
actual val supportsTflProxyTest=false
actual suspend fun probeTflProxy(proxy:TestProxy,key:String,auth:TflAuth,journey:Boolean):ProxyProbe =
    throw UnsupportedOperationException("Proxy testing is available on Android")
