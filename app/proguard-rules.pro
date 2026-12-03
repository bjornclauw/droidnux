# JNI entry points of the native modules.
-keepclasseswithmembernames class * {
    native <methods>;
}

# Called by name from native code.
-keepclassmembers class app.droidnux.display.AudioFocus { void onPlaying(boolean); }
-keepclassmembers class app.droidnux.display.AudioVolume { void onDesktopVolume(float, boolean); }
-keepclassmembers class app.droidnux.display.DisplayServer {
    void textInputFromWayland(boolean);
    void scaleFromWayland(float);
    void clipboardFromDesktop(byte[]);
}

# Called by name from native code.
-keepclassmembers class app.droidnux.display.CameraInput {
    static void onPermissionNeeded();
}

# DynamicColor references Error Prone annotations at compile time only.
-dontwarn com.google.errorprone.annotations.**
