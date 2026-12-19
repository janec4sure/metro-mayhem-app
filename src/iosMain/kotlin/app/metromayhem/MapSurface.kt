@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package app.metromayhem

import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.UIKitView
import platform.CoreGraphics.CGRectMake
import platform.WebKit.WKWebView
import platform.WebKit.WKWebViewConfiguration

@Composable actual fun MapSurface(html:String,modifier:Modifier) {
    val loaded=remember { mutableListOf<String>() }
    UIKitView(modifier=modifier,factory={
        WKWebView(frame=CGRectMake(0.0,0.0,0.0,0.0),configuration=WKWebViewConfiguration()).apply {
            customUserAgent="MetroMayhem/2.0"
        }
    },update={ view ->
        if(loaded.firstOrNull()!=html) {
            loaded.clear();loaded.add(html)
            view.loadHTMLString(html,baseURL=null)
        }
    })
}
