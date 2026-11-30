package app.droidnux.desktop

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import android.view.Surface
import app.droidnux.container.Container
import app.droidnux.container.DesktopEnvironment
import app.droidnux.container.Distro
import app.droidnux.display.DisplayServer
import app.droidnux.display.Presenter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The display server's host in the :desktop process, shared by the phone's
 * DesktopActivity and the presentation on an external display (DesktopHostService).
 * The external surface and its input come from the app's main process, over
 * the service's binder; this object keeps them in the desktop's pixels.
 */
object DesktopHost {

    private const val TAG = "DroidNux.Host"
    private const val LAUNCH_ATTEMPTS = 120
    private const val LAUNCH_RETRY_MS = 500L

    private var context: Context? = null
    private var surfaceWidth = 0
    private var desktopWidth = 0
    private var desktopHeight = 0
    /** Desktop pixels per surface pixel. */
    private var scale = 1f

    /**
     * Shows the desktop on [surface] at [desktopWidth] x [desktopHeight], starting the display
     * server and the Linux session the first time. Called on the main thread.
     */
    fun attach(
        appContext: Context,
        surface: Surface,
        surfaceWidth: Int,
        surfaceHeight: Int,
        desktopWidth: Int,
        desktopHeight: Int,
        refreshRate: Float,
    ) {
        context = appContext.applicationContext
        this.surfaceWidth = surfaceWidth
        this.desktopWidth = desktopWidth
        this.desktopHeight = desktopHeight
        scale = if (surfaceWidth > 0) desktopWidth.toFloat() / surfaceWidth else 1f

        val app = context!!
        // A session paused on the phone continues on the monitor.
        SessionPause.resume(app)
        if (!DisplayServer.running) {
            val rootfs = Container(app).installer.rootfsDir(Distro.DEBIAN_TRIXIE)
            val started = DisplayServer.start(rootfs, desktopWidth, desktopHeight)
            Log.i(TAG, "display server ${if (started) "started" else "failed to start"} at ${desktopWidth}x$desktopHeight")
            if (started) DesktopSessionService.start(app, DesktopSettings.load(app).xkbLayout(), external = true)
        } else {
            DisplayServer.resize(desktopWidth, desktopHeight)
        }
        // The notification opens the app, not the phone's desktop view.
        if (DisplayServer.running) DesktopSessionService.setExternal(app, true)
        // A monitor is not a phone: KWin's output scale is 100%, whatever the phone
        // desktop last asked for. KWin keeps that scale across sessions, and the
        // display server survives a switch, so it has to be reset every attach.
        if (DisplayServer.running) DisplayServer.setScale(1f)
        Presenter.attach(this, surface, refreshRate, refreshRate)
        Presenter.setLatchPaced(true)
        DisplayServer.redraw()
    }

    fun detach() = Presenter.detach(this)

    fun resize(width: Int, height: Int) {
        if (!DisplayServer.running || width <= 0 || height <= 0) return
        desktopWidth = width
        desktopHeight = height
        scale = if (surfaceWidth > 0) width.toFloat() / surfaceWidth else 1f
        DisplayServer.resize(width, height)
    }

    fun redraw() {
        if (DisplayServer.running) DisplayServer.redraw()
    }

    fun launchApp(id: String) {
        val appContext = context ?: return
        val rootfs = Container(appContext).installer.rootfsDir(Distro.DEBIAN_TRIXIE)
        Thread {
            repeat(LAUNCH_ATTEMPTS) {
                if (DesktopEnvironment.requestLaunch(rootfs, id)) return@Thread
                Thread.sleep(LAUNCH_RETRY_MS)
            }
            Log.w(TAG, "the session never listened for $id")
        }.start()
    }

    fun stopSession() {
        context?.let { DesktopSessionService.stop(it) }
    }

    /** Closes the phone's desktop view; its session keeps running (the monitor shows it). */
    fun finishPhoneDesktop() = DesktopActivity.finishForExternal()

    /** The desktop as it is now, saved as a PNG in Android's Pictures/DroidNux. */
    fun screenshot() {
        val appContext = context ?: return
        if (!DisplayServer.running || desktopWidth <= 0 || desktopHeight <= 0) return
        val width = desktopWidth
        val height = desktopHeight
        Thread {
            runCatching {
                val pixels = DisplayServer.snapshot(width, height) ?: error("no picture from the display server")
                val bitmap = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
                val name = "DroidNux_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(Date())}.png"
                val values = ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(android.provider.MediaStore.Images.Media.RELATIVE_PATH, "Pictures/DroidNux")
                }
                val uri = appContext.contentResolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values,
                ) ?: error("no MediaStore entry")
                appContext.contentResolver.openOutputStream(uri)!!.use {
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                }
            }.onFailure { Log.w(TAG, "cannot take a screenshot", it) }
        }.start()
    }

    fun key(evdevKeycode: Int, down: Boolean) {
        if (DisplayServer.running) DisplayServer.key(evdevKeycode, down)
    }

    fun pointer(x: Float, y: Float) {
        if (DisplayServer.running) DisplayServer.pointer(x * scale, y * scale)
    }

    fun pointerRelative(dx: Float, dy: Float) {
        if (DisplayServer.running) DisplayServer.pointerRelative(dx * scale, dy * scale)
    }

    fun button(button: Int, down: Boolean) {
        if (DisplayServer.running) DisplayServer.button(button, down)
    }

    fun scroll(dx: Float, dy: Float) {
        if (DisplayServer.running) DisplayServer.scroll(dx, dy)
    }

    fun touch(type: Int, id: Int, x: Float, y: Float) {
        if (DisplayServer.running) DisplayServer.touch(type, id, x * scale, y * scale)
    }

    fun commitText(text: String) {
        if (DisplayServer.running) DisplayServer.commitText(text)
    }

    fun preeditText(text: String) {
        if (DisplayServer.running) DisplayServer.preeditText(text)
    }

    fun setCursorVisible(visible: Boolean) = Presenter.setCursorVisible(visible)

    /** 0 unknown, 1 the last external frame used an acquire fence, 2 it used the one-latch hold. */
    fun frameSyncMode(): Int = DisplayServer.frameSyncMode()

    /** The external display switched mode or refresh rate; the nested output follows. */
    fun setDisplayRefreshRate(hz: Float) = Presenter.setDisplayRefreshRate(hz)
}
