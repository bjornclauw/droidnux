package app.droidnux.desktop

import android.app.Presentation
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.view.Display
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import android.widget.FrameLayout

/**
 * The Linux desktop's window on an external display. It is a plain surface: the
 * picture comes from the display server in :desktop, and the mouse, keys and
 * touch go back there through [ExternalDesktop].
 *
 * A presentation is a dialog, so the phone's activity stays in front on the
 * phone; this window only takes its own display.
 */
class DesktopPresentation(
    context: Context,
    display: Display,
    private val desktop: ExternalDesktop,
) : Presentation(context, display) {

    private lateinit var surfaceView: SurfaceView

    /** Keys held here: their release may not come (the window lost the focus). */
    private val keysDown = mutableSetOf<Int>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(context).apply { setBackgroundColor(Color.BLACK) }
        surfaceView = SurfaceView(context).apply {
            holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Unit

                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                    desktop.onSurface(holder.surface, width, height, display.refreshRate)
                }

                override fun surfaceDestroyed(holder: SurfaceHolder) {
                    desktop.onSurfaceGone()
                    releaseKeys()
                }
            })
            isFocusable = true
            isFocusableInTouchMode = true
            defaultFocusHighlightEnabled = false
            // The desktop draws its own cursor; Android's would be a second one.
            pointerIcon = PointerIcon.getSystemIcon(context, PointerIcon.TYPE_NULL)
            setOnGenericMotionListener { _, event -> onPointerEvent(event) }
            setOnCapturedPointerListener { _, event -> onCapturedPointer(event) }
            setOnTouchListener { _, event -> onTouch(event) }
        }
        root.addView(surfaceView)
        setContentView(root)
        window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN)
            addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onStart() {
        super.onStart()
        surfaceView.requestFocus()
        surfaceView.requestPointerCapture()
    }

    override fun onStop() {
        releaseKeys()
        super.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) surfaceView.requestPointerCapture() else releaseKeys()
    }

    /** Releases in the desktop the keys still held here, e.g. Ctrl and Alt of a shortcut. */
    private fun releaseKeys() {
        keysDown.forEach { desktop.key(it, false) }
        keysDown.clear()
    }

    // -- Keyboard ----------------------------------------------------------

    /**
     * Physical keys go to the desktop by scan code: its keymap applies the
     * layout, as on a PC. Power and volume stay with Android.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val scanCode = event.scanCode
        if (scanCode <= 0) return super.dispatchKeyEvent(event)
        if (event.keyCode == KeyEvent.KEYCODE_POWER || event.keyCode in VOLUME_KEYS) {
            return super.dispatchKeyEvent(event)
        }
        when (event.action) {
            KeyEvent.ACTION_DOWN -> if (event.repeatCount == 0 && keysDown.add(scanCode)) desktop.key(scanCode, true)
            KeyEvent.ACTION_UP -> if (keysDown.remove(scanCode)) desktop.key(scanCode, false)
        }
        return true
    }

    // -- Mouse and touch ---------------------------------------------------

    private fun onPointerEvent(event: MotionEvent): Boolean {
        desktop.setCursorVisible(true)
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_HOVER_ENTER ->
                desktop.pointer(event.x, event.y)
            MotionEvent.ACTION_SCROLL -> desktop.scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                -event.getAxisValue(MotionEvent.AXIS_VSCROLL), // Android: positive is up
            )
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                val button = xButton(event.actionButton) ?: return true
                desktop.pointer(event.x, event.y)
                desktop.button(button, event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS)
            }
            else -> return false
        }
        return true
    }

    /** Captured mouse: relative motion, accelerated by the desktop. */
    private fun onCapturedPointer(event: MotionEvent): Boolean {
        desktop.setCursorVisible(true)
        when (event.actionMasked) {
            // Button events repeat the motion of the event they come with.
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE, MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP -> {
                var dx = event.x
                var dy = event.y
                for (i in 0 until event.historySize) {
                    dx += event.getHistoricalX(i)
                    dy += event.getHistoricalY(i)
                }
                if (dx != 0f || dy != 0f) desktop.pointerRelative(dx, dy)
            }
            MotionEvent.ACTION_SCROLL -> desktop.scroll(
                event.getAxisValue(MotionEvent.AXIS_HSCROLL),
                -event.getAxisValue(MotionEvent.AXIS_VSCROLL),
            )
            MotionEvent.ACTION_BUTTON_PRESS, MotionEvent.ACTION_BUTTON_RELEASE -> {
                val button = xButton(event.actionButton) ?: return true
                desktop.button(button, event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS)
            }
            else -> return false
        }
        return true
    }

    /** A touchscreen on the monitor (if it has one), or the mouse while it drags. */
    private fun onTouch(event: MotionEvent): Boolean {
        if (event.isFromSource(InputDevice.SOURCE_MOUSE)) {
            if (event.actionMasked == MotionEvent.ACTION_MOVE) desktop.pointer(event.x, event.y)
            return true
        }
        desktop.setCursorVisible(false)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                val i = event.actionIndex
                desktop.touch(TOUCH_DOWN, event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_MOVE -> for (i in 0 until event.pointerCount) {
                desktop.touch(TOUCH_MOTION, event.getPointerId(i), event.getX(i), event.getY(i))
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP ->
                desktop.touch(TOUCH_UP, event.getPointerId(event.actionIndex), 0f, 0f)
            MotionEvent.ACTION_CANCEL -> {
                desktop.touch(TOUCH_CANCEL, 0, 0f, 0f)
                return true
            }
            else -> return true
        }
        desktop.touch(TOUCH_FRAME, 0, 0f, 0f)
        return true
    }

    private fun xButton(androidButton: Int) = when (androidButton) {
        MotionEvent.BUTTON_PRIMARY -> 1
        MotionEvent.BUTTON_TERTIARY -> 2
        MotionEvent.BUTTON_SECONDARY -> 3
        MotionEvent.BUTTON_BACK -> 8
        MotionEvent.BUTTON_FORWARD -> 9
        else -> null
    }

    private companion object {
        // DisplayServer's touch types, without loading its native library in this process.
        const val TOUCH_DOWN = 0
        const val TOUCH_MOTION = 1
        const val TOUCH_UP = 2
        const val TOUCH_FRAME = 3
        const val TOUCH_CANCEL = 4

        val VOLUME_KEYS = setOf(
            KeyEvent.KEYCODE_VOLUME_UP,
            KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE,
        )
    }
}
