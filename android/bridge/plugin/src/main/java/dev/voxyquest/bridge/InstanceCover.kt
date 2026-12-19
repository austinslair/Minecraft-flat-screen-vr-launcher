package dev.voxyquest.bridge

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.util.AtomicFile
import java.io.File
import pojlib.install.VoxyQuestInstaller
import pojlib.util.Constants

/** Store the processed cover with the instance so directory renames preserve it. */
internal object InstanceCover {
    fun file(path: String?): File? {
        if (path.isNullOrBlank()) return null
        val root = File(Constants.USER_HOME, "instances").canonicalFile
        val dir = File(path).canonicalFile
        if (dir.parentFile != root || !dir.isDirectory) return null
        return File(dir, ".voxyquest-cover.jpg").takeIf { it.canonicalFile == it }
    }

    fun forName(name: String): File? {
        val instance = VoxyQuestInstaller.readRegistry().toArray().firstOrNull { it.instanceName == name }
        return file(instance?.gameDir)
    }

    fun logo(context: Context) = File(context.filesDir, "launcher-logo.png")

    fun importImage(context: Context, name: String, uri: Uri, branding: Boolean = false) {
        require(uri.scheme == "content")
        val target = AtomicFile(if (branding) logo(context) else requireNotNull(forName(name)))
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val width = info.size.width
            val height = info.size.height
            require(width > 0 && height > 0 && width.toLong() * height <= 100_000_000L)
            val scale = minOf(1.0, 768.0 / maxOf(width, height))
            decoder.setTargetSize(maxOf(1, (width * scale).toInt()), maxOf(1, (height * scale).toInt()))
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        try {
            val stream = target.startWrite()
            try {
                check(bitmap.compress(if (branding) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG, 90, stream))
                target.finishWrite(stream)
            } catch (error: Exception) {
                target.failWrite(stream)
                throw error
            }
        } finally {
            bitmap.recycle()
        }
    }
}
