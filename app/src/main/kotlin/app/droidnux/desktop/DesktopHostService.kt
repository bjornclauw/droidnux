package app.droidnux.desktop

import android.app.Service
import android.content.Intent
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.view.Surface

/**
 * Gives the app's UI in the main process the desktop in this one: a surface on
 * an external display and the input for it. Bound only; it lives as long as the
 * desktop session does.
 */
class DesktopHostService : Service() {

    private val handler = Handler(Looper.getMainLooper())

    private val binder = object : IDesktopHost.Stub() {

        override fun attach(
            surface: Surface,
            surfaceWidth: Int,
            surfaceHeight: Int,
            desktopWidth: Int,
            desktopHeight: Int,
            refreshRate: Float,
        ) {
            handler.post {
                DesktopHost.attach(this@DesktopHostService, surface, surfaceWidth, surfaceHeight, desktopWidth, desktopHeight, refreshRate)
            }
        }

        override fun detach() {
            handler.post { DesktopHost.detach() }
        }

        override fun resize(desktopWidth: Int, desktopHeight: Int) {
            handler.post { DesktopHost.resize(desktopWidth, desktopHeight) }
        }

        override fun redraw() {
            handler.post { DesktopHost.redraw() }
        }

        override fun launchApp(id: String) = DesktopHost.launchApp(id)

        override fun stopSession() = DesktopHost.stopSession()

        override fun finishPhoneDesktop() = DesktopHost.finishPhoneDesktop()

        override fun screenshot() = DesktopHost.screenshot()

        override fun key(evdevKeycode: Int, down: Boolean) = DesktopHost.key(evdevKeycode, down)

        override fun pointer(x: Float, y: Float) = DesktopHost.pointer(x, y)

        override fun pointerRelative(dx: Float, dy: Float) = DesktopHost.pointerRelative(dx, dy)

        override fun button(button: Int, down: Boolean) = DesktopHost.button(button, down)

        override fun scroll(dx: Float, dy: Float) = DesktopHost.scroll(dx, dy)

        override fun touch(type: Int, id: Int, x: Float, y: Float) = DesktopHost.touch(type, id, x, y)

        override fun commitText(text: String) = DesktopHost.commitText(text)

        override fun preeditText(text: String) = DesktopHost.preeditText(text)

        override fun setCursorVisible(visible: Boolean) = DesktopHost.setCursorVisible(visible)

        override fun setDisplayRefreshRate(hz: Float) = DesktopHost.setDisplayRefreshRate(hz)

        override fun frameSyncMode(): Int = DesktopHost.frameSyncMode()
    }

    override fun onBind(intent: Intent?): IBinder = binder
}
