package app.metromayhem

import android.app.Application
import android.content.Context
import android.Manifest
import android.location.LocationManager
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.material3.*
import androidx.compose.ui.platform.LocalContext

class RaceApplication : Application() {
    override fun onCreate() { super.onCreate(); context = this }
    companion object { lateinit var context: Context }
}
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { RaceApp() }
    }
}
actual fun readStore(): String? = RaceApplication.context.getSharedPreferences("race",0).getString("state",null)
actual fun writeStore(value: String) { RaceApplication.context.getSharedPreferences("race",0).edit().putString("state",value).apply() }
actual fun readTflDiagnostics():String? = RaceApplication.context.getSharedPreferences("tfl_diagnostics",0).getString("reports",null)
actual fun writeTflDiagnostics(value:String) { RaceApplication.context.getSharedPreferences("tfl_diagnostics",0).edit().putString("reports",value).apply() }
actual fun epochMillis() = System.currentTimeMillis()
actual fun platformName() = "Android"

@Composable
actual fun LocationAction(onLocation: (Origin) -> Unit, onError: (String) -> Unit) {
    val context = LocalContext.current
    fun locate() {
        try {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
            val provider = if(manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
            val signal = android.os.CancellationSignal()
            manager.getCurrentLocation(provider,signal,context.mainExecutor) { loc ->
                if(loc == null) onError("Location unavailable. Choose a station instead.")
                else onLocation(Origin("${loc.latitude},${loc.longitude}","Current location"))
            }
        } catch (_: Exception) { onError("Location unavailable. Choose a station instead.") }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if(grants.values.any { it }) locate() else onError("Location permission denied.")
    }
    OutlinedButton(onClick = {
        if(context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
            context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED) locate()
        else launcher.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION,Manifest.permission.ACCESS_COARSE_LOCATION))
    }) { Text("Use GPS") }
}

@Composable
actual fun CsvFileAction(onRead:(String)->Unit,onError:(String)->Unit) {
    val context=LocalContext.current
    val launcher=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) {
            try {
                val bytes=context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if(bytes==null || bytes.size>1_000_000) onError("Select a CSV file smaller than 1 MB.")
                else onRead(bytes.toString(Charsets.UTF_8))
            } catch (_:Exception) { onError("Could not read this file.") }
        }
    }
    OutlinedButton(onClick={launcher.launch(arrayOf("text/*","application/csv","application/octet-stream"))}) { Text("Choose CSV file") }
}

@Composable
actual fun TrackLocation(enabled:Boolean,onLocation:(Origin)->Unit,onError:(String)->Unit) {
    val context=LocalContext.current
    val current by rememberUpdatedState(onLocation)
    val error by rememberUpdatedState(onError)
    DisposableEffect(enabled) {
        val manager=context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val listener=object:android.location.LocationListener {
            override fun onLocationChanged(location:android.location.Location) {
                current(Origin("${location.latitude},${location.longitude}","Current location"))
            }
        }
        if(enabled) try {
            val provider=if(manager.isProviderEnabled(LocationManager.GPS_PROVIDER)) LocationManager.GPS_PROVIDER else LocationManager.NETWORK_PROVIDER
            manager.requestLocationUpdates(provider,120000L,200f,listener,android.os.Looper.getMainLooper())
        } catch (_:Exception) { error("GPS updates unavailable.") }
        onDispose { if(enabled) try { manager.removeUpdates(listener) } catch (_:Exception) {} }
    }
}
