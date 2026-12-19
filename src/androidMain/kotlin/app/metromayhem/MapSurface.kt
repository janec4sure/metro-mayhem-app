package app.metromayhem

import android.annotation.SuppressLint
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@SuppressLint("SetJavaScriptEnabled")
@Composable actual fun MapSurface(html:String,modifier:Modifier) {
    val loaded=remember { mutableListOf<String>() }
    AndroidView(modifier=modifier,factory={ context ->
        WebView(context).apply {
            settings.javaScriptEnabled=true
            settings.allowFileAccess=false
            settings.allowContentAccess=false
            settings.userAgentString=settings.userAgentString+" MetroMayhem/2.0"
            webViewClient=WebViewClient()
        }
    },update={ view ->
        if(loaded.firstOrNull()!=html) {
            loaded.clear();loaded.add(html)
            view.loadDataWithBaseURL(null,html,"text/html","UTF-8",null)
        }
    },onRelease={ it.stopLoading();it.destroy() })
}
