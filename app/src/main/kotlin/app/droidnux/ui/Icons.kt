package app.droidnux.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** The app's line icons (24 dp grid, 1.9 dp strokes), tinted by Icon(). */
object Icons {
    val Desktop = stroke("M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M8 21h8M12 17v4")
    // A monitor in reach (the arc) and the phone it switches with.
    val Monitor = stroke(
        "M3 4h13a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H3a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z",
        "M5 20h7M8.5 16v4",
        "M19 7a5 5 0 0 1 0 8",
    )
    val Phone = stroke(
        "M7 2h10a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z",
        "M10 18h4",
    )
    val Tablet = stroke(
        "M5 2h14a2 2 0 0 1 2 2v16a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V4a2 2 0 0 1 2-2z",
        "M10 18h4",
    )
    val Apps = stroke(
        "M5.5 4h3A1.5 1.5 0 0 1 10 5.5v3A1.5 1.5 0 0 1 8.5 10h-3A1.5 1.5 0 0 1 4 8.5v-3A1.5 1.5 0 0 1 5.5 4z",
        "M15.5 4h3A1.5 1.5 0 0 1 20 5.5v3a1.5 1.5 0 0 1-1.5 1.5h-3A1.5 1.5 0 0 1 14 8.5v-3A1.5 1.5 0 0 1 15.5 4z",
        "M5.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3A1.5 1.5 0 0 1 8.5 20h-3A1.5 1.5 0 0 1 4 18.5v-3A1.5 1.5 0 0 1 5.5 14z",
        "M15.5 14h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1-1.5 1.5h-3a1.5 1.5 0 0 1-1.5-1.5v-3a1.5 1.5 0 0 1 1.5-1.5z",
    )
    val Stats = stroke("M4 19h16M7 16V10M12 16V5M17 16v-4")
    val Grip = stroke("M5 9h14M5 15h14")
    val Settings = stroke("M4 7h10M18 7h2M4 17h4M12 17h8", "M14 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0", "M8 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0")
    val System = stroke(
        "M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z",
        "M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4",
    )
    val Store = stroke("M5 8h14l-1.2 12H6.2z", "M9 8V6.5a3 3 0 0 1 6 0V8")
    val Trackpad = stroke(
        "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z",
        "M10.5 12a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0",
    )
    val Screenshot = stroke(
        "M4 8h3l2-2h6l2 2h3a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V9a1 1 0 0 1 1-1z",
        "M9 13a3 3 0 1 0 6 0a3 3 0 1 0-6 0",
    )
    val Search = stroke("M4.5 11a6.5 6.5 0 1 0 13 0a6.5 6.5 0 1 0-13 0", "M16 16l4 4")
    val Close = stroke("M6 6l12 12M18 6L6 18", width = 2.4f)
    val Sun = stroke(
        "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8",
        "M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4",
    )
    val Moon = stroke("M21 12.8A9 9 0 1 1 11.2 3 7 7 0 0 0 21 12.8z")
    val Upload = stroke("M12 16V4M7 9l5-5 5 5", "M4 15v4a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-4")

    // The selected tab's icons: the same shapes, filled.
    val DesktopFilled = solid("M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", lines = "M8 21h8M12 17v4")
    val StoreFilled = solid("M5 8h14l-1.2 12H6.2z", lines = "M9 8V6.5a3 3 0 0 1 6 0V8")
    val TrackpadFilled = solid(
        "M10.5 12a1.5 1.5 0 1 0 3 0a1.5 1.5 0 1 0-3 0",
        lines = "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z",
    )
    val SettingsFilled = solid("M14 7a2 2 0 1 0 4 0a2 2 0 1 0-4 0", "M8 17a2 2 0 1 0 4 0a2 2 0 1 0-4 0", lines = "M4 7h10M18 7h2M4 17h4M12 17h8")
    val Terminal = stroke("M5 4h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M7 9l3 3-3 3M12 15h5")
    val Check = stroke("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M8 12.5l3 3 5-6")
    val Warning = stroke("M12 3l9.5 17h-19z", "M12 10v4M12 17.5v.01")
    val Info = stroke("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 8v5M12 16v.01")
    val About = stroke("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M12 11v5M12 8v.01")
    val Pending =stroke("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0")
    val Refresh = stroke("M20 12a8 8 0 1 1-2.4-5.7", "M20 4v5h-5")
    val Edit = stroke("M4 20h4L19 9l-4-4L4 16z", "M13.5 6.5l4 4")
    val Plus =stroke("M12 5v14M5 12h14")
    val Visibility = stroke("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0")
    val VisibilityOff = stroke("M2 12s3.5-7 10-7 10 7 10 7-3.5 7-10 7S2 12 2 12z", "M9 12a3 3 0 1 0 6 0a3 3 0 1 0-6 0", "M4 4l16 16")
    val Keyboard = stroke("M4 6h16a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z", "M6 10h.01M10 10h.01M14 10h.01M18 10h.01M8 14h8")
    val User = stroke("M8 8a4 4 0 1 0 8 0a4 4 0 1 0-8 0", "M4 20c1.5-4 4.5-5 8-5s6.5 1 8 5")
    val Package = stroke("M12 3l8 4.5v9L12 21l-8-4.5v-9z", "M4 7.5l8 4.5 8-4.5M12 12v9")
    val Android = stroke("M5 16a7 7 0 0 1 14 0z", "M8 8.5L6.5 6M16 8.5L17.5 6")
    val Pulse = stroke("M3 12h4l2-6 4 12 2-6h6")
    val Pause = solid("M7 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM15 5h2a1 1 0 0 1 1 1v12a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1z")
    val Stop = solid("M8 6h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H8a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2z")
    val Back = stroke("M15 5l-7 7 7 7")
    val Chevron = stroke("M9 5l7 7-7 7")
    val Update = stroke("M12 19V5M6 11l6-6 6 6")
    val Open = stroke("M14 4h6v6M20 4l-9 9", "M18 14v4a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V8a2 2 0 0 1 2-2h4")
    val Selected = stroke("M5 12.5l4.5 4.5L19 7.5", width = 2.2f)
    val Debian = stroke("M14 4.5a7.5 7.5 0 1 0 5 9.5", "M14.5 9a3 3 0 1 0 0 6")
    val Flathub = stroke("M12 2a10 10 0 1 0 0 20a10 10 0 1 0 0-20z", "M9 7h6M9 7v10M9 12h4")
    val GitHub = solid(
        "M12 .297c-6.63 0-12 5.373-12 12 0 5.303 3.438 9.8 8.205 11.385.6.113.82-.258.82-.577 " +
            "0-.285-.01-1.04-.015-2.04-3.338.724-4.042-1.61-4.042-1.61-.546-1.385-1.335-1.755-1.335-1.755" +
            "-1.087-.744.084-.729.084-.729 1.205.084 1.838 1.236 1.838 1.236 1.07 1.835 2.809 1.305 " +
            "3.495.998.108-.776.417-1.305.76-1.605-2.665-.3-5.466-1.332-5.466-5.93 0-1.31.465-2.38 " +
            "1.235-3.22-.135-.303-.54-1.523.105-3.176 0 0 1.005-.322 3.3 1.23.96-.267 1.98-.399 " +
            "3-.405 1.02.006 2.04.138 3 .405 2.28-1.552 3.285-1.23 3.285-1.23.645 1.653.24 2.873.12 " +
            "3.176.765.84 1.23 1.91 1.23 3.22 0 4.61-2.805 5.625-5.475 5.92.42.36.81 1.096.81 2.22 " +
            "0 1.606-.015 2.896-.015 3.286 0 .315.21.69.825.57C20.565 22.092 24 17.592 24 12.297c0-6.627-5.373-12-12-12",
    )
    val Microsoft = solid("M3 3h8v8H3zM13 3h8v8h-8zM3 13h8v8H3zM13 13h8v8h-8z")

    // The store's categories.
    val Code = stroke("M8.5 7l-5 5 5 5M15.5 7l5 5-5 5")
    val Document = stroke("M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z", "M14 3v5h5M9 13h6M9 17h6")
    val Palette = stroke(
        "M12 3a9 9 0 0 0 0 18c1.2 0 2-.8 2-1.8 0-1.3-1-1.7-1-2.7 0-.9.7-1.5 1.6-1.5H17a4 4 0 0 0 4-4c0-4.4-4-8-9-8z",
        "M7.5 11.5v.01M10 7.5v.01M15 7.5v.01",
    )
    val Wallpaper = stroke(
        "M4 5h16a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2z",
        "M3 16l5-5 4 4 3-3 6 6",
        "M8.5 9.5v.01",
    )
    val Music = stroke("M9 18V5l11-2v13", "M3.5 18a2.75 2.75 0 1 0 5.5 0a2.75 2.75 0 1 0-5.5 0", "M14.5 16a2.75 2.75 0 1 0 5.5 0a2.75 2.75 0 1 0-5.5 0")
    val Globe = stroke("M3 12a9 9 0 1 0 18 0a9 9 0 1 0-18 0", "M3.5 9h17M3.5 15h17", "M12 3c2.5 2.7 3.5 5.7 3.5 9s-1 6.3-3.5 9c-2.5-2.7-3.5-5.7-3.5-9s1-6.3 3.5-9z")
    val Gamepad = stroke("M7 7h10a5 5 0 0 1 0 10c-1.6 0-2.5-1-3.3-2h-3.4c-.8 1-1.7 2-3.3 2a5 5 0 0 1 0-10z", "M7 10.5v3M5.5 12h3M16 11v.01M18 13v.01")
    val Flask = stroke("M9 3h6M10 3v6l-5.5 9.5A1.7 1.7 0 0 0 6 21h12a1.7 1.7 0 0 0 1.5-2.5L14 9V3", "M7.5 15h9")
    val Wrench = stroke("M14.7 6.3a4 4 0 0 0-5.4 5l-6 6a1.8 1.8 0 0 0 2.6 2.6l6-6a4 4 0 0 0 5-5.4l-2.6 2.6-2.2-.4-.4-2.2z")
    val Play = ImageVector.Builder("play", 24.dp, 24.dp, 24f, 24f)
        .addPath(PathParser().parsePathString("M8 5v14l11-7z").toNodes(), fill = SolidColor(Color.White))
        .build()

    private fun stroke(vararg paths: String, width: Float = 1.9f): ImageVector =
        ImageVector.Builder(paths.first().take(8), 24.dp, 24.dp, 24f, 24f).apply {
            for (path in paths) {
                addPath(
                    PathParser().parsePathString(path).toNodes(),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    /** [shapes] filled and outlined, [lines] only outlined. */
    private fun solid(vararg shapes: String, lines: String? = null): ImageVector =
        ImageVector.Builder(shapes.first().take(8) + "-filled", 24.dp, 24.dp, 24f, 24f).apply {
            for (path in shapes.toList() + listOfNotNull(lines)) {
                addPath(
                    PathParser().parsePathString(path).toNodes(),
                    fill = if (path == lines) null else SolidColor(Color.White),
                    stroke = SolidColor(Color.White),
                    strokeLineWidth = 1.9f,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()
}
