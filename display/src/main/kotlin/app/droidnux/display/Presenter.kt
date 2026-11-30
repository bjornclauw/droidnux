package app.droidnux.display

import android.view.Surface

/**
 * The presentation core's link to an Android surface. While attached, frames
 * from the display server appear on it as a hardware layer; while detached
 * the server keeps running and repaints everything on the next attach.
 */
object Presenter {

    init {
        DisplayCore // loads the native library
    }

    /** The view that attached the surface: a late detach from the other one must not remove it. */
    private var owner: Any? = null

    /**
     * Call when the surface is created or its size changes (from SurfaceHolder.Callback).
     * [owner] is the view or host that owns the surface; only that one's [detach] takes it away.
     * [maxRefreshRate]: the highest refresh rate of the surface's display, in Hz.
     * [displayRefreshRate]: the current rate of that display, announced to the nested desktop.
     */
    fun attach(owner: Any, surface: Surface, maxRefreshRate: Float, displayRefreshRate: Float) {
        this.owner = owner
        nativeAttach(surface, maxRefreshRate, displayRefreshRate)
    }

    /** Call before the surface is destroyed; ignored when another owner has attached in the meantime. */
    fun detach(owner: Any) {
        if (this.owner !== owner) return
        this.owner = null
        nativeDetach()
    }

    /** The display's mode or refresh rate changed: the nested output follows it. */
    fun setDisplayRefreshRate(refreshRate: Float) = nativeSetDisplayRefreshRate(refreshRate)

    /** The external presentation paces frames by the display's latch, not the phone's vsync. */
    fun setLatchPaced(paced: Boolean) = nativeSetLatchPaced(paced)

    /** Shows or hides the X cursor layer (hidden while the touchscreen drives the pointer). */
    fun setCursorVisible(visible: Boolean) = nativeSetCursorVisible(visible)

    /** The X cursor's height on the desktop, in desktop pixels. */
    val cursorY: Int get() = nativeCursorY()

    /** Frames presented since the process started (debug overlay). */
    val frameCount: Long get() = nativeFrameCount()

    /** Time spent preparing frames since the process started, in nanoseconds (debug overlay). */
    val frameTimeTotalNanos: Long get() = nativeFrameTimeTotal()

    /** Longest frame preparation since the previous call, in nanoseconds (debug overlay). */
    fun takeFrameTimeMaxNanos(): Long = nativeTakeFrameTimeMax()

    @JvmStatic private external fun nativeAttach(surface: Surface, maxRefreshRate: Float, displayRefreshRate: Float)
    @JvmStatic private external fun nativeDetach()
    @JvmStatic private external fun nativeSetDisplayRefreshRate(refreshRate: Float)
    @JvmStatic private external fun nativeSetLatchPaced(paced: Boolean)
    @JvmStatic private external fun nativeSetCursorVisible(visible: Boolean)
    @JvmStatic private external fun nativeCursorY(): Int
    @JvmStatic private external fun nativeFrameCount(): Long
    @JvmStatic private external fun nativeFrameTimeTotal(): Long
    @JvmStatic private external fun nativeTakeFrameTimeMax(): Long
}
