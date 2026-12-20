@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.metromayhem

import kotlinx.cinterop.*
import platform.Foundation.*
import platform.CoreLocation.*
import platform.darwin.NSObject
import androidx.compose.runtime.*
import androidx.compose.material3.*

actual fun readStore(): String? = NSUserDefaults.standardUserDefaults.stringForKey("race")
actual fun writeStore(value: String) { NSUserDefaults.standardUserDefaults.setObject(value,forKey="race") }
actual fun readTflDiagnostics():String? = NSUserDefaults.standardUserDefaults.stringForKey("tfl_diagnostics")
actual fun writeTflDiagnostics(value:String) { NSUserDefaults.standardUserDefaults.setObject(value,forKey="tfl_diagnostics") }
actual fun epochMillis(): Long = (NSDate().timeIntervalSince1970 * 1000).toLong()
actual fun platformName() = "iOS"

private class Locator(val found:(Origin)->Unit,val failed:(String)->Unit): NSObject(), CLLocationManagerDelegateProtocol {
    private val manager=CLLocationManager()
    init { manager.delegate=this }
    fun start() {
        when(manager.authorizationStatus) {
            kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse -> manager.requestLocation()
            kCLAuthorizationStatusNotDetermined -> manager.requestWhenInUseAuthorization()
            else -> failed("Location permission denied. Choose a station instead.")
        }
    }
    override fun locationManagerDidChangeAuthorization(manager: CLLocationManager) {
        when(manager.authorizationStatus) {
            kCLAuthorizationStatusAuthorizedAlways, kCLAuthorizationStatusAuthorizedWhenInUse -> manager.requestLocation()
            kCLAuthorizationStatusDenied, kCLAuthorizationStatusRestricted -> failed("Location permission denied.")
        }
    }
    override fun locationManager(manager: CLLocationManager, didUpdateLocations: List<*>) {
        val location=didUpdateLocations.lastOrNull() as? CLLocation ?: return
        val coordinate=location.coordinate.useContents { "$latitude,$longitude" }
        found(Origin(coordinate,"Current location"))
    }
    override fun locationManager(manager: CLLocationManager, didFailWithError: NSError) {
        failed("Location unavailable. Choose a station instead.")
    }
}
@Composable
actual fun LocationAction(onLocation: (Origin) -> Unit, onError: (String) -> Unit) {
    val locator=remember { Locator(onLocation,onError) }
    OutlinedButton(onClick={locator.start()}) { Text("Use GPS") }
}
fun MainViewController() = androidx.compose.ui.window.ComposeUIViewController { RaceApp() }

private class CsvDelegate(val read:(String)->Unit,val fail:(String)->Unit):
    NSObject(), platform.UIKit.UIDocumentPickerDelegateProtocol {
    override fun documentPicker(controller:platform.UIKit.UIDocumentPickerViewController,didPickDocumentsAtURLs:List<*>) {
        val url=didPickDocumentsAtURLs.firstOrNull() as? NSURL ?: return
        val access=url.startAccessingSecurityScopedResource()
        try {
            val content=NSString.stringWithContentsOfURL(url,encoding=NSUTF8StringEncoding,error=null)
            if(content==null || content.length>1_000_000L) fail("Could not read CSV or file exceeds 1 MB.")
            else read(content.toString())
        } finally { if(access) url.stopAccessingSecurityScopedResource() }
    }
}
@Composable
actual fun CsvFileAction(onRead:(String)->Unit,onError:(String)->Unit) {
    val delegate=remember { CsvDelegate(onRead,onError) }
    OutlinedButton(onClick={
        val picker=platform.UIKit.UIDocumentPickerViewController(
            documentTypes=listOf("public.comma-separated-values-text","public.text"),
            inMode=platform.UIKit.UIDocumentPickerMode.UIDocumentPickerModeImport)
        picker.delegate=delegate
        val root=platform.UIKit.UIApplication.sharedApplication.keyWindow?.rootViewController
        var top=root
        while(top?.presentedViewController!=null) top=top?.presentedViewController
        top?.presentViewController(picker,animated=true,completion=null)
    }) { Text("Choose CSV file") }
}

private class TrackingDelegate(val found:(Origin)->Unit): NSObject(), CLLocationManagerDelegateProtocol {
    private val manager=CLLocationManager()
    init { manager.delegate=this }
    fun start() { manager.distanceFilter=200.0;manager.startUpdatingLocation() }
    fun stop() { manager.stopUpdatingLocation() }
    override fun locationManager(manager:CLLocationManager,didUpdateLocations:List<*>) {
        val location=didUpdateLocations.lastOrNull() as? CLLocation ?: return
        val coordinate=location.coordinate.useContents { "$latitude,$longitude" }
        found(Origin(coordinate,"Current location"))
    }
}
@Composable
actual fun TrackLocation(enabled:Boolean,onLocation:(Origin)->Unit,onError:(String)->Unit) {
    val current by rememberUpdatedState(onLocation)
    val tracker=remember { TrackingDelegate { current(it) } }
    DisposableEffect(enabled) {
        if(enabled) tracker.start()
        onDispose { if(enabled) tracker.stop() }
    }
}
