@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.metromayhem

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Image
import kotlinx.cinterop.*
import platform.Foundation.*

actual fun decodeMapTile(bytes:ByteArray):ImageBitmap? = try {
    Image.makeFromEncoded(bytes).toComposeImageBitmap()
} catch (_:Exception) { null }

private fun cachePath(key:String):String =
    (NSSearchPathForDirectoriesInDomains(NSCachesDirectory,NSUserDomainMask,true).first() as String)+"/metro-map-"+key

actual fun readMapCache(key:String):ByteArray? = try {
    val data=NSData.dataWithContentsOfFile(cachePath(key))
    if(data==null || data.length==0UL) null else data.bytes?.readBytes(data.length.toInt())
} catch (_:Exception) { null }

actual fun writeMapCache(key:String,bytes:ByteArray) {
    if(bytes.isEmpty()) return
    bytes.usePinned { pinned ->
        NSData.create(bytes=pinned.addressOf(0),length=bytes.size.toULong()).writeToFile(cachePath(key),atomically=true)
    }
}
