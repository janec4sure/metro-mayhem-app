package app.metromayhem

import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap

actual fun decodeMapTile(bytes:ByteArray):ImageBitmap? =
    BitmapFactory.decodeByteArray(bytes,0,bytes.size)?.asImageBitmap()

actual fun readMapCache(key:String):ByteArray? = try {
    java.io.File(RaceApplication.context.cacheDir,"metro-map-"+key).takeIf { it.isFile }?.readBytes()
} catch (_:Exception) { null }

actual fun writeMapCache(key:String,bytes:ByteArray) {
    java.io.File(RaceApplication.context.cacheDir,"metro-map-"+key).writeBytes(bytes)
}
