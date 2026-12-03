package app.droidnux.desktop

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.droidnux.display.DisplayServer
import java.io.File

/** The desktop's last picture, shown on the Home and taken before a pause or an exit. */
object DesktopThumbnail {
    private const val TAG = "DroidNux.Desktop"

    fun file(context: Context) = File(context.filesDir, "desktop-thumbnail.webp")

    /**
     * Saves the display server's desktop at [width] x [height] to [file], then calls [then]
     * on the main thread. Safe to call with no desktop: [then] still runs.
     */
    fun save(context: Context, width: Int, height: Int, then: (() -> Unit)? = null) {
        Thread {
            runCatching {
                if (!DisplayServer.running || width <= 0 || height <= 0) return@runCatching
                val pixels = DisplayServer.snapshot(width, height) ?: return@runCatching
                val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
                val file = file(context)
                val temp = File(file.path + ".new")
                temp.outputStream().use { bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSY, 90, it) }
                temp.renameTo(file)
            }.onFailure { Log.w(TAG, "cannot save the desktop's thumbnail", it) }
            then?.let { Handler(Looper.getMainLooper()).post(it) }
        }.start()
    }
}
