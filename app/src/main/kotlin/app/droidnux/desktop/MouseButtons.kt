package app.droidnux.desktop

import android.view.MotionEvent

/**
 * A physical mouse's buttons, as X numbered presses and releases with no doubles.
 * Devices differ in how they say a button changed: ACTION_DOWN (with the new
 * buttonState) then ACTION_BUTTON_PRESS, only the DOWN/UP with buttonState, or a
 * BUTTON_PRESS without its action button. Only changes are sent, so every way
 * ends up the same. Back and forward are left to Android's own keys.
 *
 * Moves never release a button: a device that reports a held button only on
 * some moves must not end a drag.
 */
class MouseButtons(private val out: (button: Int, down: Boolean) -> Unit) {

    /** Android button bits sent as down. */
    private var held = 0

    fun event(action: Int, actionButton: Int, buttonState: Int) {
        when (action) {
            MotionEvent.ACTION_BUTTON_PRESS ->
                if (actionButton and TRACKED != 0) set(actionButton and TRACKED, true)
                else if (actionButton == 0) sync(buttonState, true)
            MotionEvent.ACTION_BUTTON_RELEASE ->
                if (actionButton and TRACKED != 0) set(actionButton and TRACKED, false)
                else if (actionButton == 0) sync(buttonState, false)
            MotionEvent.ACTION_DOWN -> {
                sync(buttonState, true)
                sync(buttonState, false)
            }
            MotionEvent.ACTION_UP -> sync(0, false) // the last button is up
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_HOVER_MOVE -> sync(buttonState, true)
            MotionEvent.ACTION_CANCEL -> releaseAll()
        }
    }

    /** Everything sent as down goes up: capture was lost, or the device went away. */
    fun releaseAll() = sync(0, false)

    /** The buttons' state as this class sent it. */
    fun holding() = held != 0

    /** Presses (down) or releases (!down) what state says differs from what was sent. */
    private fun sync(state: Int, down: Boolean) {
        val want = state and TRACKED
        val change = if (down) want and held.inv() else held and want.inv()
        var bit = MotionEvent.BUTTON_PRIMARY
        while (bit <= MotionEvent.BUTTON_TERTIARY) {
            if (change and bit != 0) set(bit, down)
            bit = bit shl 1
        }
    }

    private fun set(bits: Int, down: Boolean) {
        var bit = MotionEvent.BUTTON_PRIMARY
        while (bit <= MotionEvent.BUTTON_TERTIARY) {
            if (bits and bit != 0 && (held and bit != 0) != down) {
                if (down) held = held or bit else held = held and bit.inv()
                out(xButton(bit), down)
            }
            bit = bit shl 1
        }
    }

    private companion object {
        const val TRACKED = MotionEvent.BUTTON_PRIMARY or MotionEvent.BUTTON_SECONDARY or MotionEvent.BUTTON_TERTIARY

        /** X button numbering: 1 left, 2 middle, 3 right. */
        fun xButton(bit: Int) = when (bit) {
            MotionEvent.BUTTON_PRIMARY -> 1
            MotionEvent.BUTTON_TERTIARY -> 2
            MotionEvent.BUTTON_SECONDARY -> 3
            else -> 0
        }
    }
}
