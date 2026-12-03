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
    /** The first look for a display after the app comes up: one already there is not a new plug. */
    private var firstFind = true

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

    /** How the last external frame reached Android: 0 unknown, 1 acquire fence, 2 one-latch hold. */
    var syncMode by mutableStateOf(0)
        private set

    /** The desktop is on that monitor now. */
    var active by mutableStateOf(false)
        private set

    /** The session is running: the desktop's service is bound (and may be on the phone or the monitor). */
    var running by mutableStateOf(false)
        private set

    /** The user chose the phone while a monitor is connected: the presentation stays away until they switch back. */
    var phonePreferred by mutableStateOf(false)
        private set

    /** Where the desktop goes; [phonePreferred] mirrors it for Compose and [DesktopSettings] carries it to :desktop. */
    private var target = DisplayTarget.AUTO

    /** The phone's window holds the mouse: its motion goes to the monitor, not to the phone UI. */
    private var mouseCaptured = false

    /** The 1x1 focusable view that holds the pointer capture, as Android requires. */
    private var captureView: MouseCaptureView? = null

    /** Buttons of the physical mouse, whichever way this Android reports them. */
    private val mouseButtons = MouseButtons { xButton, down -> button(xButton, down) }

    /** The tab's PC keyboard covers the bottom of the phone: the tab bar steps aside. */
    var keyboardShown by mutableStateOf(false)

    fun attach(activity: Activity) {
        if (this.activity !== null && this.activity !== activity) {
            // A second MainActivity (the launcher opened the app again) takes over.
            // Its window is the one with the focus; the capture view and the service
            // binding of the old one cannot capture the pointer or show anything.
            Log.i(TAG, "another activity instance")
            unbind()
            captureView?.let { (it.parent as? ViewGroup)?.removeView(it) }
            captureView = null
            mouseCaptured = false
        }
        if (this.activity == null) {
            // A fresh process: the target the two processes shared last (a new monitor plug resets it below).
            target = DesktopSettings.loadDisplayTarget(activity)
            phonePreferred = target == DisplayTarget.PHONE
        }
        this.activity = activity
        displays?.unregisterDisplayListener(displayListener)
        displays = activity.getSystemService(DisplayManager::class.java).also {
            it.registerDisplayListener(displayListener, handler)
        }
        firstFind = true
        findDisplay()
    }

    /** The activity that owns this desktop went away; a stale one does not take the new one down. */
    fun detach(activity: Activity) {
        if (this.activity !== activity) return
        displays?.unregisterDisplayListener(displayListener)
        displays = null
        dismiss()
        captureView?.let { (it.parent as? ViewGroup)?.removeView(it) }
        captureView = null
        unbind()
        this.activity = null
        resumed = false
        keyboardShown = false
    }

    fun onResume(activity: Activity) {
        // Back to an older instance after the newer one finished: it takes over again.
        if (this.activity !== activity) attach(activity)
        resumed = true
        Log.i(TAG, "resume, display=${display?.name}")
        show()
    }

    fun onPause(activity: Activity) {
        if (this.activity !== activity) return
        resumed = false
        Log.i(TAG, "pause")
        dismiss()
    }

    /** The phone's window gained or lost the focus; the mouse follows the desktop while it is active. */
    fun onWindowFocus(activity: Activity, hasFocus: Boolean) {
        if (this.activity !== activity) return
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
        setTarget(DisplayTarget.EXTERNAL)
        stopped = false
        if (host == null) {
            // The desktop process is gone: bind to it again before the surface comes.
            unbind()
            bound = false
        }
        show()
        sendLaunch()
    }

    /** Moves the desktop to the phone, keeping the session: the monitor goes black until switched back. */
    fun switchToPhone(context: android.content.Context) {
        if (!connected || display?.displayId == Display.DEFAULT_DISPLAY) return
        setTarget(DisplayTarget.PHONE)
        dismiss()
        context.startActivity(android.content.Intent(context, DesktopActivity::class.java))
    }

    /** Moves the desktop back to the connected monitor, closing the phone's desktop view. */
    fun switchToMonitor() {
        if (!connected) return
        setTarget(DisplayTarget.EXTERNAL)
        stopped = false
        bridge { it.finishPhoneDesktop() }
        show()
    }

    /** Ends the session, as the tab's Stop button does. */
    fun stop() {
        stopped = true
        running = false
        runCatching { host?.stopSession() }.onFailure { Log.w(TAG, "stop: $it") }
        dismiss()
        // No desktop process left waiting behind a binding; Start binds again.
        unbind()
    }

    /** Remembers the target for the app's UI (:desktop reads it from the same file). */
    private fun setTarget(target: DisplayTarget) {
        if (this.target == target) return
        this.target = target
        phonePreferred = target == DisplayTarget.PHONE
        val activity = activity ?: return
        DesktopSettings.saveDisplayTarget(activity, target)
    }

    fun screenshot() = runCatching { host?.screenshot() }.onFailure { Log.w(TAG, "screenshot: $it") }

    /** The session paused or resumed: the monitor keeps the picture, with a small tag while paused. */
    fun setPaused(paused: Boolean) {
        presentation?.setPaused(paused)
    }

    // -- The presentation --------------------------------------------------

    private fun show() {
        val activity = activity ?: return
        val display = display ?: return
        if (!resumed || !ready || stopped || phonePreferred || presentation != null) return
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
        syncMode = 0
        lastSurface = null
        releaseMouse()
        runCatching { current.dismiss() }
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

    /** Reads the mode the desktop used for its last external frame (the tab polls it). */
    fun refreshSyncMode() {
        val host = host ?: return
        syncMode = try {
            host.frameSyncMode()
        } catch (e: RemoteException) {
            Log.w(TAG, "frame sync mode: $e")
            0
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
        }

        override fun onDisplayRemoved(displayId: Int) {
            if (displayId == display?.displayId) {
                display = null
                connected = false
                monitor = null
                dismiss()
                stopped = false // plugged in again, it starts again
                setTarget(DisplayTarget.AUTO)
            }
        }
    }

    private fun findDisplay() {
        val manager = displays ?: return
        val found = manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION)
            .firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
        val previous = display
        val first = firstFind
        firstFind = false
        if (found != null && found.displayId == previous?.displayId) {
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
            stopped = false
            setTarget(DisplayTarget.AUTO)
        } else {
            // The system's own presentation (if any) is dismissed as ours takes the display.
            dismiss()
            stopped = false
            // A monitor plugged in while the app runs takes the desktop. One already connected
            // when the app starts leaves the target the user chose (the display switch).
            if (previous == null && (!first || target == DisplayTarget.AUTO)) setTarget(DisplayTarget.EXTERNAL)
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
            running = true
            runCatching { service?.linkToDeath(death, 0) }
            // A phone's desktop view may still be behind the Home: the monitor takes over.
            if (display != null && !phonePreferred) runCatching { binder.finishPhoneDesktop() }
            show()
            sendLaunch()
            attachSurface()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            host = null
            running = false
            // The desktop process is gone (the session ended, or it crashed): no automatic
            // restart, or a dead session would start again and again.
            stopped = true
            dismiss()
        }

        override fun onBindingDied(name: ComponentName?) {
            host = null
            running = false
            stopped = true
            dismiss()
            // The desktop process is gone; Start binds again (no idle process behind it).
            unbind()
        }
    }

    private val death = IBinder.DeathRecipient {
        handler.post {
            host = null
            running = false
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
        super.onPointerCaptureChange(hasCapture)
        if (hasCapture) {
            // Mouse moves must not wait for the phone screen's next frame.
            requestUnbufferedDispatch(InputDevice.SOURCE_CLASS_POINTER)
        }
        onCaptureChanged(hasCapture)
    }
}
