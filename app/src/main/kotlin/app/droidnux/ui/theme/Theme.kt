package app.droidnux.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import android.content.Context
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.droidnux.container.Container
import app.droidnux.container.DesktopEnvironment
import app.droidnux.container.Distro
import app.droidnux.desktop.DesktopSettings
import java.io.File
import org.json.JSONObject

/**
 * The theme color chosen in the settings ([DesktopSettings.themeColor]): the
 * wallpaper's on Android 12+, the desktop's generated palette, or one of
 * MoonVibe's fixed palettes.
 */
object ThemeColor {
    const val DYNAMIC = "dynamic"
    const val DESKTOP = "desktop"

    /** The roles the desktop's last wallpaper wrote for the app. */
    const val DESKTOP_FILE = "desktop-colors.json"

    /** Every color this device offers, in the settings' order. */
    val choices: List<String> =
        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) listOf(DYNAMIC) else emptyList()) +
            listOf(DESKTOP) + FixedPalettes.keys

    private val defaultChoice: String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) DYNAMIC else FixedPalettes.keys.first()

    /** The one picked in this process's settings, so the open screens change with it. */
    var picked by mutableStateOf<String?>(null)

    /** Changes when a wallpaper rewrites [DESKTOP_FILE]. */
    var desktopRevision by mutableStateOf(0)
        private set

    fun desktopChanged() {
        desktopRevision++
    }

    /** [saved], or the default when it is empty or not offered here. */
    fun resolve(saved: String): String = saved.takeIf { it in choices } ?: defaultChoice

    fun saved(context: Context): String = resolve(DesktopSettings.load(context).themeColor)
}

/** The app's colors in [color]; the desktop's own views (DesktopColors) read them too. */
fun darkColors(context: Context, color: String = ThemeColor.saved(context)): ColorScheme =
    when {
        color == ThemeColor.DYNAMIC && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            dynamicDarkColorScheme(context)
        color == ThemeColor.DESKTOP ->
            desktopColors(context)
                ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) dynamicDarkColorScheme(context) else FixedPalettes.values.first()
        else -> FixedPalettes[color] ?: FixedPalettes.values.first()
    }

/** The last wallpaper's Material roles, written by [app.droidnux.desktop.WallpaperTheme]. */
fun desktopColors(context: Context): ColorScheme? = runCatching {
    val file = File(context.filesDir, ThemeColor.DESKTOP_FILE)
    if (!file.isFile) return null
    val json = JSONObject(file.readText())
    val base = FixedPalettes.values.first()
    fun role(key: String, fallback: Color): Color =
        json.optString(key).takeIf { it.isNotEmpty() }
            ?.let { Color(android.graphics.Color.parseColor(it)) }
            ?: fallback
    // Plasma keeps the scheme's primary but replaces its selection with the
    // accent it derives from the wallpaper, so read those live from kdeglobals.
    val plasma = plasmaSelection(context)
    val selection = plasma?.background ?: role("primaryContainer", base.primaryContainer)
    val onSelection = plasma?.foreground ?: role("onPrimaryContainer", base.onPrimaryContainer)
    base.copy(
        primary = role("primary", base.primary),
        onPrimary = role("onPrimary", base.onPrimary),
        primaryContainer = selection,
        onPrimaryContainer = onSelection,
        inversePrimary = role("inversePrimary", base.inversePrimary),
        primaryFixed = role("primaryFixed", base.primaryFixed),
        primaryFixedDim = role("primaryFixedDim", base.primaryFixedDim),
        onPrimaryFixed = role("onPrimaryFixed", base.onPrimaryFixed),
        onPrimaryFixedVariant = role("onPrimaryFixedVariant", base.onPrimaryFixedVariant),
        secondary = role("secondary", base.secondary),
        onSecondary = role("onSecondary", base.onSecondary),
        secondaryContainer = selection,
        onSecondaryContainer = onSelection,
        secondaryFixed = role("secondaryFixed", base.secondaryFixed),
        secondaryFixedDim = role("secondaryFixedDim", base.secondaryFixedDim),
        onSecondaryFixed = role("onSecondaryFixed", base.onSecondaryFixed),
        onSecondaryFixedVariant = role("onSecondaryFixedVariant", base.onSecondaryFixedVariant),
        tertiary = role("tertiary", base.tertiary),
        onTertiary = role("onTertiary", base.onTertiary),
        tertiaryContainer = role("tertiaryContainer", base.tertiaryContainer),
        onTertiaryContainer = role("onTertiaryContainer", base.onTertiaryContainer),
        tertiaryFixed = role("tertiaryFixed", base.tertiaryFixed),
        tertiaryFixedDim = role("tertiaryFixedDim", base.tertiaryFixedDim),
        onTertiaryFixed = role("onTertiaryFixed", base.onTertiaryFixed),
        onTertiaryFixedVariant = role("onTertiaryFixedVariant", base.onTertiaryFixedVariant),
        error = role("error", base.error),
        onError = role("onError", base.onError),
        errorContainer = role("errorContainer", base.errorContainer),
        onErrorContainer = role("onErrorContainer", base.onErrorContainer),
        background = role("background", base.background),
        onBackground = role("onBackground", base.onBackground),
        surface = role("surface", base.surface),
        onSurface = role("onSurface", base.onSurface),
        surfaceVariant = role("surfaceVariant", base.surfaceVariant),
        onSurfaceVariant = role("onSurfaceVariant", base.onSurfaceVariant),
        surfaceTint = plasma?.accent ?: role("primary", base.primary),
        inverseSurface = role("inverseSurface", base.inverseSurface),
        inverseOnSurface = role("inverseOnSurface", base.inverseOnSurface),
        outline = role("outline", base.outline),
        outlineVariant = role("outlineVariant", base.outlineVariant),
        scrim = role("scrim", base.scrim),
        surfaceBright = role("surfaceBright", base.surfaceBright),
        surfaceDim = role("surfaceDim", base.surfaceDim),
        surfaceContainerLowest = role("surfaceContainerLowest", base.surfaceContainerLowest),
        surfaceContainerLow = role("surfaceContainerLow", base.surfaceContainerLow),
        surfaceContainer = role("surfaceContainer", base.surfaceContainer),
        surfaceContainerHigh = role("surfaceContainerHigh", base.surfaceContainerHigh),
        surfaceContainerHighest = role("surfaceContainerHighest", base.surfaceContainerHighest),
    )
}.getOrNull()

/** A fingerprint of the desktop's live accent and selection, when Plasma changes it after an apply. */
fun desktopSignature(context: Context): String? = plasmaSelection(context)
    ?.let { "${it.accent?.value}/${it.background?.value}/${it.foreground?.value}" }

private class PlasmaSelection(val accent: Color?, val background: Color?, val foreground: Color?)

/**
 * The accent and selection colours Plasma derives from the wallpaper and keeps
 * in kdeglobals. The generated scheme's own selection is replaced by these, so
 * they are what the desktop actually shows.
 */
private fun plasmaSelection(context: Context): PlasmaSelection? = runCatching {
    val rootfs = Container(context).installer.rootfsDir(Distro.DEBIAN_TRIXIE)
    val user = DesktopSettings.load(context).user
    val file = File(DesktopEnvironment.userHome(rootfs, user), ".config/kdeglobals")
    if (!file.isFile) return null
    var section = ""
    var accent: Color? = null
    var background: Color? = null
    var foreground: Color? = null
    file.forEachLine { raw ->
        val line = raw.trim()
        if (line.startsWith("[")) {
            section = line
        } else if (section == "[General]" && line.startsWith("AccentColor=")) {
            accent = kdeColor(line.substringAfter('='))
        } else if (section == "[Colors:Selection]" && line.startsWith("BackgroundNormal=")) {
            background = kdeColor(line.substringAfter('='))
        } else if (section == "[Colors:Selection]" && line.startsWith("ForegroundNormal=")) {
            foreground = kdeColor(line.substringAfter('='))
        }
    }
    if (accent == null && background == null) return null
    PlasmaSelection(accent, background, foreground)
}.getOrNull()

/** A KConfig colour: "#rrggbb", or "r,g,b" as Plasma writes accents. */
private fun kdeColor(value: String): Color? {
    if (value.startsWith("#")) return runCatching { Color(android.graphics.Color.parseColor(value)) }.getOrNull()
    val rgb = value.split(',').mapNotNull { it.trim().toIntOrNull() }
    if (rgb.size < 3) return null
    return Color(rgb[0].coerceIn(0, 255), rgb[1].coerceIn(0, 255), rgb[2].coerceIn(0, 255))
}

/** Tighter corners than Material's own, for dialogs, menus, text fields and cards. */
private val DroidNuxShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(18.dp),
)

/** DroidNux is dark-only, like MoonVibe. A new theme color fades in. */
@Composable
fun DroidNuxTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val color = ThemeColor.picked ?: remember { ThemeColor.saved(context) }
    val revision = ThemeColor.desktopRevision
    val target = remember(color, revision) { darkColors(context, color) }
    @Composable
    fun animated(role: Color) = animateColorAsState(role, tween(250), label = "theme").value
    val colors = target.copy(
        primary = animated(target.primary),
        onPrimary = animated(target.onPrimary),
        primaryContainer = animated(target.primaryContainer),
        onPrimaryContainer = animated(target.onPrimaryContainer),
        secondary = animated(target.secondary),
        secondaryContainer = animated(target.secondaryContainer),
        onSecondaryContainer = animated(target.onSecondaryContainer),
        tertiary = animated(target.tertiary),
        background = animated(target.background),
        surface = animated(target.surface),
        surfaceContainerLowest = animated(target.surfaceContainerLowest),
        surfaceContainerLow = animated(target.surfaceContainerLow),
        surfaceContainer = animated(target.surfaceContainer),
        surfaceContainerHigh = animated(target.surfaceContainerHigh),
        surfaceContainerHighest = animated(target.surfaceContainerHighest),
        onSurface = animated(target.onSurface),
        onSurfaceVariant = animated(target.onSurfaceVariant),
        outline = animated(target.outline),
        outlineVariant = animated(target.outlineVariant),
    )
    MaterialTheme(colorScheme = colors, shapes = DroidNuxShapes, content = content)
}
