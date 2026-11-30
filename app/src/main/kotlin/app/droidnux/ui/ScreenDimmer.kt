package app.droidnux.ui

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Dims the phone while the Linux desktop is on the monitor. Not the monitor: that is a separate
 * window on its own display. The Touchpad tab also turns monochrome, so the phone can be used as a
 * quiet remote control without lighting the room.
 *
 * Main thread only.
 */
object ScreenDimmer {

    /** The phone window's brightness while dimmed. */
    const val DIM_BRIGHTNESS = 0.08f

    private val handler = Handler(Looper.getMainLooper())

    var dimmed by mutableStateOf(false)
        private set

    /** The Touchpad tab is current: while dimmed it is monochrome, and touches do not wake it. */
    var touchpadActive by mutableStateOf(false)
        private set

    /** The Touchpad's grayscale, on top of the dim brightness. */
    val monochrome: Boolean get() = dimmed && touchpadActive

    private var enabled = false
    private var paused = false
    private var timeoutMs = 0L

    private val dim = Runnable {
        if (enabled && !paused) dimmed = true
    }

    /** [seconds] without input before dimming; [enabled] while the desktop is on the monitor. */
    fun configure(seconds: Int, enabled: Boolean) {
        this.enabled = enabled
        setTimeout(seconds)
        if (enabled) restart() else restore()
    }

    /** The Settings row changed; 0 turns it off. */
    fun setTimeout(seconds: Int) {
        val next = seconds.coerceAtLeast(0) * 1000L
        if (next == timeoutMs) return
        timeoutMs = next
        if (next == 0L) restore() else restart()
    }

    /** The presentation came or went. */
    fun setEnabled(enabled: Boolean) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        if (enabled) restart() else restore()
    }

    /** A touch or key: on other screens it also wakes the phone; on the dimmed Touchpad it only acts. */
    fun interaction() {
        if (!enabled || paused) return
        if (dimmed) {
            if (!touchpadActive) restore()
        } else {
            restart()
        }
    }

    /** Back to full brightness and color, and the timer starts again. */
    fun restore() {
        handler.removeCallbacks(dim)
        if (dimmed) dimmed = false
        restart()
    }

    fun pause() {
        paused = true
        handler.removeCallbacks(dim)
        if (dimmed) dimmed = false
    }

    fun resume() {
        paused = false
        restart()
    }

    /** The pager moved: leaving the Touchpad wakes the phone, as its navigation is the way out. */
    fun setTouchpadShown(active: Boolean) {
        if (touchpadActive == active) return
        touchpadActive = active
        if (!active && dimmed) restore()
    }

    private fun restart() {
        handler.removeCallbacks(dim)
        if (enabled && !paused && timeoutMs > 0 && !dimmed) handler.postDelayed(dim, timeoutMs)
    }
}
