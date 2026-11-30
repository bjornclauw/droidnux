package app.droidnux.desktop

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.RemoteException
import android.util.Log
import android.view.Display
import android.view.InputDevice
import android.view.MotionEvent
import android.view.Surface
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Linux desktop on an external display, with the phone left to the app.
 *
 * The desktop itself (the display server and the session) lives in the
 * :desktop process; this object is in the app's process. It watches the
 * displays, shows a [DesktopPresentation] on the monitor, and passes the
 * presentation's surface and input to [DesktopHostService]. Plugging a monitor
 * in starts the desktop; unplugging it only takes the picture away.
 *
 * Main thread only.
 */
object ExternalDesktop : CapturedTouchpad.Input {

    private const val TAG = "DroidNux.External"
    private const val SHOW_RETRY_MS = 500L

    private val handler = Handler(Looper.getMainLooper())
    private var activity: Activity? = null
    private var displays: DisplayManager? = null
    private var display: Display? = null
    private var presentation: DesktopPresentation? = null
    private var host: IDesktopHost? = null
    private var bound = false
    private var resumed = false
    private var ready = false

    /** The user stopped the session: no automatic start again until the monitor is replugged or they start it. */
    private var stopped = false
    private var launch: String? = null
    /** Failed presentation attempts since the last success. */
    private var showRetries = 0

    /** The presentation's surface and size, to attach again when the desktop process comes back. */
    private var lastSurface: Surface? = null
    private var lastWidth = 0
    private var lastHeight = 0
    private var lastRefresh = 0f

    /** A monitor is connected: the tab can offer the desktop. */
    var connected by mutableStateOf(false)
        private set

    /** The monitor's current mode, as the tab shows it: "PL2466H · 1920×1080 · 60 Hz". */
    var monitor by mutableStateOf<String?>(null)
        private set

    /** The desktop is on that monitor now. */
    var active by mutableStateOf(false)
        private set

    /** The phone's window holds the mouse: its motion goes to the monitor, not to the phone UI. */
    private var mouseCaptured = false

    /** The 1x1 focusable view that holds the pointer capture, as Android requires. */
    private var captureView: MouseCaptureView? = null

    /** Buttons of the physical mouse, whichever way this Android reports them. */
    private val mouseButtons = MouseButtons { xButton, down -> button(xButton, down) }

    /** The tab's PC keyboard covers the bottom of the phone: the tab bar steps aside. */
    var keyboardShown by mutableStateOf(false)

    fun attach(activity: Activity) {
        this.activity = activity
        displays = activity.getSystemService(DisplayManager::class.java).also {
            it.registerDisplayListener(displayListener, handler)
        }
        findDisplay()
    }

    fun detach() {
        displays?.unregisterDisplayListener(displayListener)
        displays = null
        dismiss()
        releasePhoneRefresh()
        captureView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        captureView = null
        unbind()
        activity = null
        resumed = false
        keyboardShown = false
    }

    fun onResume() {
        resumed = true
        Log.i(TAG, "resume, display=${display?.name}")
        show()
    }

    fun onPause() {
        resumed = false
        Log.i(TAG, "pause")
        dismiss()
    }

    /** The phone's window gained or lost the focus; the mouse follows the desktop while it is active. */
    fun onWindowFocus(hasFocus: Boolean) {
        if (hasFocus) captureMouse() else releaseMouse()
    }

    /** The app is installed and has its account: a monitor now shows the desktop. */
    fun setReady(ready: Boolean) {
        this.ready = ready
        if (ready) show() else dismiss()
    }

    /**
     * The desktop from Home's card or a Linux app: shows it on the monitor, starting
     * the session again if it was stopped. [app] goes to the session once it listens.
     */
    fun open(app: String? = null) {
        if (app != null) launch = app
        stopped = false
        if (host == null) {
            // The desktop process is gone: bind to it again before the surface comes.
            unbind()
            bound = false
        }
        show()
        sendLaunch()
    }

    /** Ends the session, as the tab's Stop button does. */
    fun stop() {
        stopped = true
        runCatching { host?.stopSession() }.onFailure { Log.w(TAG, "stop: $it") }
        dismiss()
        // No desktop process left waiting behind a binding; Start binds again.
        unbind()
    }

    fun screenshot() = runCatching { host?.screenshot() }.onFailure { Log.w(TAG, "screenshot: $it") }

    // -- The presentation --------------------------------------------------

    private fun show() {
        val activity = activity ?: return
        val display = display ?: return
        if (!resumed || !ready || stopped || presentation != null) return
        bind()
        val next = DesktopPresentation(activity, display, this)
        next.setOnDismissListener {
            if (presentation === next) {
                presentation = null
                active = false
            }
        }
        try {
            next.show()
            presentation = next
            active = true
            showRetries = 0
            requestPhoneRefresh(display.refreshRate)
            Log.i(TAG, "desktop on ${display.name}")
            // The window may not have the focus in this same frame; onWindowFocus retries.
            handler.post { captureMouse() }
            sendLaunch()
        } catch (e: Exception) {
            // The display went away, or the system refuses a presentation on it.
            Log.w(TAG, "cannot show the desktop on ${display.name}: $e")
            runCatching { next.dismiss() }
            // A replug can leave the first window add racing the new display: try again.
            if (showRetries++ < 2 && display.isValid) {
                handler.postDelayed({ if (presentation == null) show() }, SHOW_RETRY_MS)
            }
        }
    }

    private fun dismiss() {
        val current = presentation ?: return
        Log.i(TAG, "dismiss")
        presentation = null
        active = false
        lastSurface = null
        releaseMouse()
        releasePhoneRefresh()
        runCatching { current.dismiss() }
    }

    /**
     * The host's vsync comes from the phone's display, so while the desktop is on a
     * monitor the phone screen is asked to run at (or as close as it has to) the
     * monitor's rate. The nested compositor then shares the monitor's cadence instead
     * of producing frames between its own.
     */
    private fun requestPhoneRefresh(targetHz: Float) {
        if (targetHz <= 0f) return
        val activity = activity ?: return
        val display = displays?.getDisplay(Display.DEFAULT_DISPLAY) ?: return
        val current = display.mode
        val sameSize = display.supportedModes.filter {
            it.physicalWidth == current.physicalWidth && it.physicalHeight == current.physicalHeight
        }
        // Exact match first, then a whole multiple (2x, 3x), then a divisor (half),
        // then the closest rate. That avoids the 90-on-60 (1.5x) cadence.
        val mode = sameSize.minByOrNull { score(it.refreshRate, targetHz) } ?: return
        if (activity.window.attributes.preferredDisplayModeId == mode.modeId) return
        activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = mode.modeId }
        Log.i(TAG, "phone display prefers mode ${mode.modeId} at ${mode.refreshRate} Hz (monitor $targetHz Hz)")
        handler.postDelayed({
            val actual = displays?.getDisplay(Display.DEFAULT_DISPLAY)?.refreshRate ?: 0f
            Log.i(TAG, "phone display runs at $actual Hz (asked ${mode.refreshRate} for $targetHz)")
        }, 1000)
    }

    private fun score(hz: Float, target: Float): Float {
        val ratio = hz / target
        val whole = abs(ratio - ratio.roundToInt())
        // A lower-than-target integer divisor is a valid but less smooth choice.
        val divisorPenalty = if (hz < target) 100f else 0f
        return whole * 1000f + divisorPenalty + abs(hz - target)
    }

    /** The desktop is gone: the phone screen takes its own refresh rate again. */
    private fun releasePhoneRefresh() {
        val activity = activity ?: return
        if (activity.window.attributes.preferredDisplayModeId == 0) return
        activity.window.attributes = activity.window.attributes.apply { preferredDisplayModeId = 0 }
        Log.i(TAG, "phone display mode released")
    }

    private fun sendLaunch() {
        val id = launch ?: return
        val host = host ?: return
        launch = null
        runCatching { host.launchApp(id) }.onFailure { Log.w(TAG, "launch: $it") }
    }

    /** The presentation's surface, from its SurfaceHolder. */
    internal fun onSurface(surface: Surface, width: Int, height: Int, refreshRate: Float) {
        // The desktop follows the mode the monitor connected with. Forcing a
        // preferredDisplayModeId is ignored by OxygenOS/ColorOS (DroidDeck's
        // ExternalOutputScreen documents the same), and would leave the session
        // and the panel disagreeing.
        lastSurface = surface
        lastWidth = width
        lastHeight = height
        lastRefresh = refreshRate
        Log.i(TAG, "surface ${width}x$height")
        attachSurface()
    }

    private fun attachSurface() {
        val host = host ?: return
        val surface = lastSurface?.takeIf { it.isValid } ?: return
        if (lastWidth <= 0 || lastHeight <= 0) return
        runCatching { host.attach(surface, lastWidth, lastHeight, lastWidth, lastHeight, lastRefresh) }
            .onFailure { Log.w(TAG, "attach: $it") }
    }

    internal fun onSurfaceGone() {
        lastSurface = null
        runCatching { host?.detach() }.onFailure { Log.w(TAG, "detach: $it") }
    }

    // -- Input -------------------------------------------------------------

    fun key(evdevKeycode: Int, down: Boolean) = bridge { it.key(evdevKeycode, down) }
    fun pointer(x: Float, y: Float) = bridge { it.pointer(x, y) }
    override fun pointerRelative(dx: Float, dy: Float) = bridge { it.pointerRelative(dx, dy) }
    override fun button(button: Int, down: Boolean) = bridge { it.button(button, down) }
    override fun scroll(dx: Float, dy: Float) = bridge { it.scroll(dx, dy) }
    fun touch(type: Int, id: Int, x: Float, y: Float) = bridge { it.touch(type, id, x, y) }
    fun commitText(text: String) = bridge { it.commitText(text) }
    fun preeditText(text: String) = bridge { it.preeditText(text) }
    fun setCursorVisible(visible: Boolean) = bridge { it.setCursorVisible(visible) }

    // -- The physical mouse -------------------------------------------------

    /**
     * A physical mouse while the desktop is on the monitor. Android keeps the pointer on the
     * phone's display, so a 1x1 focusable view captures it (the window's DecorView cannot) and
     * the relative motion is sent on. Touch on the phone is not affected.
     */
    private fun captureMouse() {
        val activity = activity ?: return
        if (!active || mouseCaptured || !activity.hasWindowFocus()) return
        val decor = activity.window?.decorView as? ViewGroup ?: return
        val view = captureView ?: MouseCaptureView(
            activity,
            onCapturedPointer = { forwardMouse(it) },
            onCaptureChanged = { has ->
                Log.i(TAG, "mouse capture ${if (has) "granted" else "lost"}")
                if (!has) {
                    mouseCaptured = false
                    mouseButtons.releaseAll()
                    // Focus changes can cost the capture; take it back while the desktop is up.
                    if (active) handler.post { captureMouse() }
                }
            },
        ).also {
            decor.addView(it, ViewGroup.LayoutParams(1, 1))
            captureView = it
        }
        view.requestFocus()
        view.requestPointerCapture()
        mouseCaptured = true
        handler.postDelayed({
            if (mouseCaptured && !view.hasPointerCapture()) {
                // Not granted: the uncaptured fallback (mouseEvent) still reaches the desktop.
                mouseCaptured = false
                Log.w(TAG, "mouse capture not granted")
            }
        }, 300)
    }

    private fun releaseMouse() {
        if (!mouseCaptured) return
        mouseCaptured = false
        captureView?.releasePointerCapture()
        mouseButtons.releaseAll()
    }

    private fun forwardMouse(event: MotionEvent) {
        setCursorVisible(true)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                var dx = event.x
                var dy = event.y
                for (i in 0 until event.historySize) {
                    dx += event.getHistoricalX(i)
                    dy += event.getHistoricalY(i)
                }
                mouseButtons.event(event.actionMasked, 0, event.buttonState)
                if (dx != 0f || dy != 0f) pointerRelative(dx, dy)
            }
            MotionEvent.ACTION_SCROLL -> scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                -event.getAxisValue(MotionEvent.AXIS_VSCROLL), // Android: positive is up
            )
            else -> mouseButtons.event(event.actionMasked, event.actionButton, event.buttonState)
        }
    }

    /**
     * A mouse event before capture is granted (or after it is lost): the phone still shows its
     * pointer, and the relative axes carry the motion. Consuming it keeps the phone UI clean.
     */
    fun mouseEvent(event: MotionEvent): Boolean {
        if (!active || mouseCaptured) return false
        if (!event.isFromSource(InputDevice.SOURCE_MOUSE) &&
            !event.isFromSource(InputDevice.SOURCE_MOUSE_RELATIVE)
        ) return false
        // The capture can be lost when the window changes focus: take it back on the
        // first mouse event, as XDesk does, so the phone's pointer disappears again.
        captureMouse()
        setCursorVisible(true)
        when (event.actionMasked) {
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> {
                val dx = event.getAxisValue(MotionEvent.AXIS_RELATIVE_X)
                val dy = event.getAxisValue(MotionEvent.AXIS_RELATIVE_Y)
                mouseButtons.event(event.actionMasked, 0, event.buttonState)
                if (dx != 0f || dy != 0f) pointerRelative(dx, dy)
            }
            MotionEvent.ACTION_SCROLL -> scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                -event.getAxisValue(MotionEvent.AXIS_VSCROLL),
            )
            else -> mouseButtons.event(event.actionMasked, event.actionButton, event.buttonState)
        }
        return true
    }

    private inline fun bridge(call: (IDesktopHost) -> Unit) {
        val host = host ?: return
        try {
            call(host)
        } catch (e: RemoteException) {
            Log.w(TAG, "desktop process gone: $e")
        }
    }

    // -- Displays and the desktop process ----------------------------------

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = findDisplay()
        override fun onDisplayChanged(displayId: Int) {
            if (displayId != display?.displayId) {
                findDisplay()
                return
            }
            // The same monitor switched mode or refresh rate: the desktop and the nested output follow.
            val current = displays?.getDisplay(displayId) ?: return
            display = current
            monitor = describe(current)
            bridge { it.setDisplayRefreshRate(current.refreshRate) }
            requestPhoneRefresh(current.refreshRate)
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == display?.displayId) {
                display = null
                connected = false
                monitor = null
                dismiss()
                stopped = false // plugged in again, it starts again
            }
        }
    }

    private fun findDisplay() {
        val manager = displays ?: return
        val found = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && !it.isInternal }
        if (found != null && found.displayId == display?.displayId) {
            // A replug can keep the id but replace the Display object; keep the fresh one.
            display = found
            if (presentation?.display?.isValid == false) {
                dismiss()
                show()
            }
            return
        }
        display = found
        connected = found != null
        monitor = describe(found)
        if (found == null) {
            dismiss()
            unbind()
            stopped = false
        } else {
            // The system's own presentation (if any) is dismissed as ours takes the display.
            dismiss()
            stopped = false
            show()
        }
    }

    /** The monitor's name and current mode, for the touchpad tab. */
    private fun describe(display: Display?): String? {
        if (display == null) return null
        val mode = display.mode
        return "${display.name} · ${mode.physicalWidth}×${mode.physicalHeight} · ${mode.refreshRate.roundToInt()} Hz"
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = IDesktopHost.Stub.asInterface(service) ?: return
            host = binder
            runCatching { service?.linkToDeath(death, 0) }
            show()
            sendLaunch()
            attachSurface()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            host = null
            // The desktop process is gone (the session ended, or it crashed): no automatic
            // restart, or a dead session would start again and again.
            stopped = true
            dismiss()
        }

        override fun onBindingDied(name: ComponentName?) {
            host = null
            stopped = true
            dismiss()
            // The desktop process is gone; Start binds again (no idle process behind it).
            unbind()
        }
    }

    private val death = IBinder.DeathRecipient {
        handler.post {
            host = null
            stopped = true
            dismiss()
        }
    }

    private fun bind() {
        val activity = activity ?: return
        if (bound) return
        bound = activity.bindService(
            Intent(activity, DesktopHostService::class.java), connection, Context.BIND_AUTO_CREATE,
        )
    }

    private fun unbind() {
        val activity = activity ?: return
        if (!bound) return
        bound = false
        runCatching { activity.unbindService(connection) }
        host = null
    }
}

/**
 * The 1x1 focusable view that captures the mouse: the window's DecorView is not focusable,
 * so pointer capture requested on it is granted to the window but never dispatched to it.
 * xdesx uses the same shape.
 */
private class MouseCaptureView(
    context: Context,
    private val onCapturedPointer: (MotionEvent) -> Unit,
    private val onCaptureChanged: (Boolean) -> Unit,
) : View(context) {

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setOnCapturedPointerListener { _, event ->
            onCapturedPointer(event)
            true
        }
    }

    override fun onPointerCaptureChange(hasCapture: Boolean) {
        if (hasCapture) {
            // Mouse moves must not wait for the phone screen's next frame.
            requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_NONE)
            requestUnbufferedDispatch(InputDevice.SOURCE_MOUSE_RELATIVE)
        }
        onCaptureChanged(hasCapture)
    }
}
