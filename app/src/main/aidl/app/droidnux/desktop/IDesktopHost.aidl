package app.droidnux.desktop;

import android.view.Surface;

/**
 * The desktop of the :desktop process, for the app's UI in the main process:
 * a presentation surface on an external display, and the input that goes with it.
 *
 * Coordinates are surface pixels; the desktop process scales them to the
 * desktop's own resolution.
 */
interface IDesktopHost {
    void attach(in Surface surface, int surfaceWidth, int surfaceHeight,
                int desktopWidth, int desktopHeight, float refreshRate);
    void detach();
    void resize(int desktopWidth, int desktopHeight);
    void redraw();

    /** Starts [id] in the session when it listens (starting the session first if needed). */
    oneway void launchApp(String id);
    void stopSession();
    /** Closes the phone's DesktopActivity (its session keeps running on the external display). */
    void finishPhoneDesktop();
    /** Saves the desktop as a PNG in Pictures/DroidNux. */
    oneway void screenshot();

    oneway void key(int evdevKeycode, boolean down);
    oneway void pointer(float x, float y);
    oneway void pointerRelative(float dx, float dy);
    oneway void button(int button, boolean down);
    oneway void scroll(float dx, float dy);
    oneway void touch(int type, int id, float x, float y);
    oneway void commitText(String text);
    oneway void preeditText(String text);
    oneway void setCursorVisible(boolean visible);

    /** The external display switched mode or refresh rate. */
    oneway void setDisplayRefreshRate(float hz);

    /** How the last external frame reached Android: 0 unknown, 1 acquire fence, 2 one-latch hold. */
    int frameSyncMode();
}
