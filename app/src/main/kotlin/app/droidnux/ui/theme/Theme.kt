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
    base.copy(
        primary = role("primary", base.primary),
        onPrimary = role("onPrimary", base.onPrimary),
        primaryContainer = role("primaryContainer", base.primaryContainer),
        onPrimaryContainer = role("onPrimaryContainer", base.onPrimaryContainer),
        inversePrimary = role("inversePrimary", base.inversePrimary),
        secondary = role("secondary", base.secondary),
        onSecondary = role("onSecondary", base.onSecondary),
        secondaryContainer = role("secondaryContainer", base.secondaryContainer),
        onSecondaryContainer = role("onSecondaryContainer", base.onSecondaryContainer),
        tertiary = role("tertiary", base.tertiary),
        onTertiary = role("onTertiary", base.onTertiary),
        tertiaryContainer = role("tertiaryContainer", base.tertiaryContainer),
        onTertiaryContainer = role("onTertiaryContainer", base.onTertiaryContainer),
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
        surfaceTint = role("primary", base.surfaceTint),
        inverseSurface = role("inverseSurface", base.inverseSurface),
        inverseOnSurface = role("inverseOnSurface", base.inverseOnSurface),
        outline = role("outline", base.outline),
        outlineVariant = role("outlineVariant", base.outlineVariant),
        scrim = role("scrim", base.scrim),
        surfaceBright = role("surfaceContainerHighest", base.surfaceBright),
        surfaceDim = role("surfaceDim", base.surfaceDim),
        surfaceContainerLowest = role("surfaceContainerLowest", base.surfaceContainerLowest),
        surfaceContainerLow = role("surfaceContainerLow", base.surfaceContainerLow),
        surfaceContainer = role("surfaceContainer", base.surfaceContainer),
        surfaceContainerHigh = role("surfaceContainerHigh", base.surfaceContainerHigh),
        surfaceContainerHighest = role("surfaceContainerHighest", base.surfaceContainerHighest),
    )
}.getOrNull()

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
