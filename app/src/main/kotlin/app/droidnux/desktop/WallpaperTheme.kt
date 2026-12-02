package app.droidnux.desktop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import app.droidnux.color.DroidNuxPalette
import app.droidnux.color.DroidNuxTerminal
import app.droidnux.container.DesktopEnvironment
import app.droidnux.ui.OmarchyBackground
import app.droidnux.ui.OmarchyCatalog
import app.droidnux.ui.theme.ThemeColor
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Writes a wallpaper's Material You theme into the desktop user's home: the
 * Plasma colour scheme, the Konsole scheme and profile, the Starship palette,
 * pywal's colours and the wallpaper itself. The running session is asked to
 * apply it; without one the files and a pending marker are enough for the next
 * start. The colour maths are the KDE Material You Colors 2.3.0 ones (see
 * [DroidNuxPalette] and [DroidNuxTerminal]).
 */
object WallpaperTheme {
    const val SCHEME_ID = "DroidNux"
    private const val LIGHT_SCHEME_ID = "DroidNuxLight"
    private const val THEME_NAME = "DroidNux"
    private const val STARSHIP_MARKER = "# DroidNux: generated, the wallpaper sets the palette"
    private const val WALLPAPER_DIR = ".local/share/wallpapers/DroidNux"
    private const val WALLPAPER_POINTER = ".local/share/droidnux/wallpaper"
    private const val PENDING = ".local/share/droidnux/theme-pending"
    private const val THEME_SCHEME = ".local/share/droidnux/theme-scheme"
    /** Whether the desktop actually has the light theme now; applying dark after light also resets the icons. */
    private const val APPLIED_LIGHT = "wallpaper-light"
    private const val STARSHIP = ".config/starship.toml"
    private const val STARSHIP_BACKUP = ".config/starship.toml.droidnux-backup"
    private const val KONSOLE_FONT = "JetBrainsMono NF,11,-1,5,50,0,0,0,0,0,0,0,0,0,0,1"
    private const val FONT = "Noto Sans,11,-1,5,400,0,0,0,0,0,0,0,0,0,0,1"
    private const val SMALL_FONT = "Noto Sans,9,-1,5,400,0,0,0,0,0,0,0,0,0,0,1"

    /** Whether the desktop's last applied theme is the light one; the switch starts here. */
    fun isLight(context: Context): Boolean =
        runCatching { File(context.filesDir, APPLIED_LIGHT).takeIf { it.isFile }?.readText()?.trim() == "1" }
            .getOrDefault(false)

    /** Applies [background]: downloads it, derives the palette and writes everything. */
    suspend fun apply(
        context: Context,
        rootfs: File,
        user: String,
        background: OmarchyBackground,
        light: Boolean = false,
    ): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val image = OmarchyCatalog.image(context, background)
                writeTheme(
                    context, rootfs, user, image,
                    name = "${background.theme}/${background.name}",
                    wallpaperName = "${background.sha}.jpg",
                    reset = false,
                    light = light,
                )
            }
        }

    /**
     * Returns to the DroidNux default wallpaper, deriving its colours exactly
     * like a custom wallpaper, then restores Breeze style/icons, panel 50 and
     * fonts 11/9.
     */
    suspend fun reset(context: Context, rootfs: File, user: String, light: Boolean = false): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val image = DesktopEnvironment.defaultWallpaperFile(rootfs).takeIf { it.isFile }
                ?: DesktopEnvironment.wallpaperFile(rootfs).takeIf { it.isFile }
                ?: error("default wallpaper missing")
            writeTheme(
                context, rootfs, user, image,
                name = "DroidNux default",
                wallpaperName = "default.jpg",
                reset = true,
                light = light,
            )
        }
    }

    private fun writeTheme(
        context: Context,
        rootfs: File,
        user: String,
        image: File,
        name: String,
        wallpaperName: String,
        reset: Boolean,
        light: Boolean,
    ) {
        val bitmap = decode(image)
        try {
            val palette = palette(bitmap)
            val terminal = if (light) DroidNuxTerminal.light(palette) else DroidNuxTerminal.dark(palette)
            val schemeId = if (light) LIGHT_SCHEME_ID else SCHEME_ID
            val iconsChanged = isLight(context) != light
            // The app's own "From your desktop" theme stays dark until it follows light mode too.
            writeAppColors(context, palette)
            val guestHome = "/home/${user.ifEmpty { "droidnux" }}"
            // Plasma applies a JPEG named by content; WebP in an extensionless
            // file was not picked up consistently.
            val wallpaperFile = "$WALLPAPER_DIR/$wallpaperName"
            val wallpaper = "$guestHome/$wallpaperFile"
            val jpeg = ByteArrayOutputStream().use { output ->
                check(bitmap.compress(Bitmap.CompressFormat.JPEG, 92, output)) { "cannot encode wallpaper" }
                output.toByteArray()
            }

            writeUser(rootfs, user, ".local/share/color-schemes/$schemeId.colors", renderPlasma(context, palette, name, light))
            // The live tab scheme has a new name on every apply, so Konsole loads it fresh.
            val live = "${SCHEME_ID}Live${System.currentTimeMillis().toString(36)}"
            val description = if (light) "$THEME_NAME Light ($name)" else "$THEME_NAME ($name)"
            val liveDescription = if (light) "$THEME_NAME Light Live ($name)" else "$THEME_NAME Live ($name)"
            writeUser(rootfs, user, ".local/share/konsole/$SCHEME_ID.colorscheme", renderKonsole(context, terminal, description))
            writeUser(rootfs, user, ".local/share/konsole/$live.colorscheme", renderKonsole(context, terminal, liveDescription))
            writeUser(rootfs, user, ".local/share/droidnux/konsole-scheme", "$live\n".toByteArray())
            writeUser(rootfs, user, ".local/share/konsole/$SCHEME_ID.profile", konsoleProfile(SCHEME_ID))
            writeUser(rootfs, user, ".local/share/konsole/${SCHEME_ID}Tmp.profile", konsoleTempProfile(live))
            writeUser(rootfs, user, wallpaperFile, jpeg)
            writeUser(rootfs, user, WALLPAPER_POINTER, "$wallpaper\n".toByteArray())
            writeUser(rootfs, user, ".cache/wal/colors.json", renderWal(terminal, wallpaper))
            writeStarship(rootfs, user, renderStarship(context))
            writeKonsoleDefault(rootfs, user)
            writeUser(rootfs, user, THEME_SCHEME, "$schemeId\n".toByteArray())
            writePlasmaConfig(
                rootfs, user,
                reset = reset,
                wallpaper = "file://$wallpaper",
                schemeId = schemeId,
                light = light,
                iconsChanged = iconsChanged,
            )
            writePending(rootfs, user, if (reset) "reset" else "apply")
            DesktopEnvironment.requestLaunch(rootfs, DesktopEnvironment.THEME_DESKTOP_ID)
            runCatching { File(context.filesDir, APPLIED_LIGHT).writeText(if (light) "1" else "0") }
        } finally {
            bitmap.recycle()
        }
    }

    private fun decode(image: File): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(image.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 4096 || bounds.outHeight / sample > 4096) sample *= 2
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeFile(image.path, options) ?: error("cannot read ${image.name}")
    }

    private fun palette(bitmap: Bitmap): DroidNuxPalette.Palette {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        // The app's copy is a little smaller than an 8K image: the 128px Lanczos pass is the same.
        return DroidNuxPalette.fromPixels(pixels, bitmap.width, bitmap.height)
    }

    private fun renderPlasma(context: Context, palette: DroidNuxPalette.Palette, name: String, light: Boolean): ByteArray {
        val roles = if (light) palette.light else palette.dark
        val extras = if (light) palette.extrasLight else palette.extrasDark
        val values = roles.mapValues { hex(it.value) }.toMutableMap()
        for ((key, color) in extras) {
            values["extra_${key}_color"] = hex(color.color)
            values["extra_${key}_container"] = hex(color.container)
        }
        values["SCHEME_ID"] = if (light) LIGHT_SCHEME_ID else SCHEME_ID
        values["SCHEME_NAME"] = if (light) "$name (Light)" else name
        val template = if (light) "theme/plasma-light.colors.template" else "theme/plasma-dark.colors.template"
        return render(asset(context, template), values).toByteArray()
    }

    private fun renderKonsole(context: Context, terminal: DroidNuxTerminal.Palette, description: String): ByteArray {
        val values = mutableMapOf(
            "background" to rgb(terminal.background),
            "backgroundIntense" to rgb(terminal.backgroundIntense),
            "backgroundFaint" to rgb(terminal.backgroundFaint),
            "foreground" to rgb(terminal.foreground),
            "foregroundIntense" to rgb(terminal.foregroundIntense),
            "foregroundFaint" to rgb(terminal.foregroundFaint),
            "SCHEME_NAME" to description,
        )
        for (i in 0..23) values["color$i"] = rgb(terminal.colors[i])
        return render(asset(context, "theme/konsole.colorscheme.template"), values).toByteArray()
    }

    private fun konsoleProfile(scheme: String): ByteArray =
        ("[General]\nName=$THEME_NAME\nParent=FALLBACK/\n\n[Appearance]\n" +
            "ColorScheme=$scheme\nFont=$KONSOLE_FONT\n").toByteArray()

    /** A second name for the same profile, so a running Konsole switches and reloads its colours. */
    private fun konsoleTempProfile(scheme: String): ByteArray =
        ("[General]\nName=${SCHEME_ID}Tmp\nParent=$SCHEME_ID\n\n[Appearance]\n" +
            "ColorScheme=$scheme\nFont=$KONSOLE_FONT\n").toByteArray()

    private fun renderStarship(context: Context): String {
        val base = asset(context, "theme/starship.toml.template").trimStart('\uFEFF')
        return STARSHIP_MARKER + "\n" + base
    }

    private fun renderWal(terminal: DroidNuxTerminal.Palette, wallpaper: String): ByteArray {
        val special = JSONObject()
            .put("background", hex(terminal.background))
            .put("backgroundIntense", hex(terminal.backgroundIntense))
            .put("backgroundFaint", hex(terminal.backgroundFaint))
            .put("foreground", hex(terminal.foreground))
            .put("foregroundIntense", hex(terminal.foregroundIntense))
            .put("foregroundFaint", hex(terminal.foregroundFaint))
            .put("cursor", hex(terminal.cursor))
        val colors = JSONObject()
        for (i in 0..23) colors.put("color$i", hex(terminal.colors[i]))
        val wal = JSONObject()
            .put("wallpaper", wallpaper)
            .put("alpha", "100")
            .put("special", special)
            .put("colors", colors)
        return wal.toString(2).toByteArray()
    }

    private fun writeStarship(rootfs: File, user: String, content: String) {
        val home = DesktopEnvironment.userHome(rootfs, user)
        val file = File(home, STARSHIP)
        if (!file.isFile) {
            writeUser(rootfs, user, STARSHIP, content.toByteArray())
            return
        }
        val text = file.readText()
        if (text.contains(STARSHIP_MARKER)) {
            writeUser(rootfs, user, STARSHIP, content.toByteArray())
            return
        }
        // The user's own prompt: keep it aside, then use the ANSI-coloured DroidNux prompt.
        val backup = File(home, STARSHIP_BACKUP)
        if (!backup.isFile) writeUser(rootfs, user, STARSHIP_BACKUP, text.toByteArray())
        writeUser(rootfs, user, STARSHIP, content.toByteArray())
    }

    private fun writeKonsoleDefault(rootfs: File, user: String) {
        setKey(rootfs, user, ".config/konsolerc", "Desktop Entry", "DefaultProfile", "$SCHEME_ID.profile")
    }

    /** The parts Plasma reads without the live apply: colour scheme, fonts, panel height and wallpaper. */
    private fun writePlasmaConfig(
        rootfs: File,
        user: String,
        reset: Boolean,
        wallpaper: String,
        schemeId: String,
        light: Boolean,
        iconsChanged: Boolean,
    ) {
        setKey(rootfs, user, ".config/kdeglobals", "General", "ColorScheme", schemeId)
        for (key in listOf("font", "menuFont", "toolBarFont", "activeFont")) {
            setKey(rootfs, user, ".config/kdeglobals", "General", key, FONT)
        }
        setKey(rootfs, user, ".config/kdeglobals", "General", "smallestReadableFont", SMALL_FONT)
        if (reset) {
            setKey(rootfs, user, ".config/kdeglobals", "Icons", "Theme", if (light) "breeze" else "breeze-dark")
            setKey(rootfs, user, ".config/kdeglobals", "KDE", "widgetStyle", "Breeze")
            setKey(rootfs, user, ".config/kdeglobals", "KDE", "LookAndFeelPackage", "org.droidnux.desktop")
            setKey(rootfs, user, ".config/plasmarc", "Theme", "name", "default")
        } else if (light) {
            // A light desktop needs light icons, also when the app data outlived the rootfs.
            setKey(rootfs, user, ".config/kdeglobals", "Icons", "Theme", "breeze")
        } else if (iconsChanged) {
            // Back from light mode: the original dark icons.
            setKey(rootfs, user, ".config/kdeglobals", "Icons", "Theme", "breeze-dark")
        }

        val applets = readUser(rootfs, user, ".config/plasma-org.kde.plasma.desktop-appletsrc")
        for (id in containments(applets, "org.kde.panel")) {
            setKey(rootfs, user, ".config/plasmashellrc", "PlasmaViews][Panel $id][Defaults", "thickness", "50")
        }
        val desktop = containments(applets, "org.kde.plasma.folder").firstOrNull()
        if (desktop != null) {
            setKey(
                rootfs, user,
                ".config/plasma-org.kde.plasma.desktop-appletsrc",
                "Containments][$desktop][Wallpaper][org.kde.image][General",
                "Image", wallpaper,
            )
        }
    }

    /** The containment ids whose direct plugin is [plugin]. */
    internal fun containments(text: String, plugin: String): List<String> {
        val out = mutableListOf<String>()
        var id: String? = null
        var matches = false
        fun flush() {
            if (id != null && matches) out += id!!
            id = null
            matches = false
        }
        for (line in text.lineSequence()) {
            val trimmed = line.trim()
            val header = TOP_LEVEL.find(trimmed)
            if (header != null) {
                flush()
                id = header.groupValues[1]
            } else if (trimmed.startsWith("[")) {
                flush()
            } else if (trimmed.startsWith("plugin=")) {
                matches = trimmed.substringAfter('=').trim() == plugin
            }
        }
        flush()
        return out
    }

    private val TOP_LEVEL = Regex("^\\[Containments]\\[(\\d+)]$")

    private fun readUser(rootfs: File, user: String, path: String): String =
        runCatching { File(DesktopEnvironment.userHome(rootfs, user), path).takeIf { it.isFile }?.readText() }.getOrNull().orEmpty()

    private fun writeUser(rootfs: File, user: String, path: String, content: ByteArray) {
        DesktopEnvironment.writeUserFile(rootfs, user, path, content)
    }

    /** Sets [key] in the nested KConfig [section], creating the section and file when needed. */
    private fun setKey(rootfs: File, user: String, path: String, section: String, key: String, value: String) {
        val old = readUser(rootfs, user, path)
        val updated = setKey(old, section, key, value)
        if (updated != old) writeUser(rootfs, user, path, updated.toByteArray())
    }

    internal fun setKey(text: String, section: String, key: String, value: String): String {
        val lines = text.lineSequence().toMutableList()
        val header = "[$section]"
        val start = lines.indexOfFirst { it.trim() == header }
        if (start < 0) {
            if (lines.isNotEmpty() && lines.last().isNotBlank()) lines += ""
            lines += header
            lines += "$key=$value"
            return lines.joinToString("\n", postfix = "\n")
        }
        var end = start + 1
        while (end < lines.size && !lines[end].trimStart().startsWith("[")) end++
        val line = (start + 1 until end).firstOrNull { lines[it].substringBefore('=').trim() == key }
        if (line != null) lines[line] = "$key=$value" else lines.add(end, "$key=$value")
        return lines.joinToString("\n", postfix = "\n")
    }

    private fun writePending(rootfs: File, user: String, mode: String) {
        writeUser(rootfs, user, PENDING, "$mode\n".toByteArray())
    }

    private fun asset(context: Context, path: String): String =
        context.assets.open(path).use { it.readBytes().decodeToString() }

    private fun render(template: String, values: Map<String, String>): String =
        Regex("\\{\\{([A-Za-z0-9_]+)\\}\\}").replace(template) { match ->
            values[match.groupValues[1]] ?: error("missing theme value ${match.value}")
        }

    /**
     * Saves the desktop palette for the app's own "From your desktop" theme.
     * Plasma's accent and selection are not part of it (the desktop derives
     * them after applying); the app reads those live from kdeglobals.
     */
    private fun writeAppColors(context: Context, palette: DroidNuxPalette.Palette) {
        val json = JSONObject()
        for ((key, argb) in palette.dark) json.put(key, hex(argb))
        val file = File(context.filesDir, ThemeColor.DESKTOP_FILE)
        val temp = File(context.filesDir, "${ThemeColor.DESKTOP_FILE}.new")
        temp.writeText(json.toString())
        if (!temp.renameTo(file)) {
            temp.copyTo(file, overwrite = true)
            temp.delete()
        }
    }

    private fun hex(argb: Int) = String.format(Locale.ROOT, "#%06x", argb and 0xffffff)

    private fun rgb(argb: Int) =
        "${(argb shr 16) and 0xff},${(argb shr 8) and 0xff},${argb and 0xff}"
}

