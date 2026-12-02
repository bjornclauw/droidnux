package app.droidnux.ui

import android.content.Context
import app.droidnux.container.AppStore
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * One background in an Omarchy theme, deduplicated across versions. The same
 * artwork may have been a png, a webp or a differently named file in another
 * release; the catalog generation keeps one representative.
 */
data class OmarchyBackground(
    val theme: String,
    val file: String,
    val path: String,
    val sha: String,
    val version: String,
) {
    /** The file name without its extension, for the preview title. */
    val name: String get() = file.substringBeforeLast('.')

    /** The file on GitHub, at the version that carries this representative. */
    val url: String get() = "https://raw.githubusercontent.com/omacom/omarchy/$version/$path"

    /** A stable identity for settings and the cache; versions/formats do not matter. */
    val key: String get() = "${theme.lowercase()}/${name.lowercase()}"
}

/**
 * The backgrounds of every Omarchy version, bundled at build time from the
 * GitHub tags. Identical or renamed/converted copies are collapsed to one
 * entry, so each wallpaper appears once. `omarchy` itself is never listed.
 */
object OmarchyCatalog {
    private const val CATALOG = "omarchy/catalog.json"

    /** The bundled catalog, read from the APK. */
    suspend fun load(context: Context): Result<List<OmarchyBackground>> = withContext(Dispatchers.IO) {
        runCatching {
            context.assets.open(CATALOG).use { stream ->
                parse(stream.readBytes().decodeToString())
            }
        }
    }

    /** The background's image, downloaded once and kept by content hash. */
    suspend fun image(context: Context, background: OmarchyBackground): File = withContext(Dispatchers.IO) {
        val file = File(context.filesDir, "omarchy/images/${background.sha}/${background.file}")
        if (!file.isFile || file.length() == 0L) {
            file.parentFile?.mkdirs()
            AppStore.download(background.url, file)
        }
        file
    }

    internal fun parse(text: String): List<OmarchyBackground> {
        val array = JSONArray(text)
        val out = LinkedHashMap<String, OmarchyBackground>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val theme = item.optString("theme")
            val file = item.optString("file")
            val path = item.optString("path")
            val sha = item.optString("sha")
            val version = item.optString("version")
            if (theme.isEmpty() || file.isEmpty() || path.isEmpty() || sha.isEmpty() || version.isEmpty()) continue
            if (branded(file)) continue
            val background = OmarchyBackground(theme, file, path, sha, version)
            out[background.key] = background
        }
        return out.values.sortedWith(compareBy({ it.theme }, { it.name }))
    }

    /** The branded Omarchy/Omakub demo art is not a user wallpaper. */
    private fun branded(file: String): Boolean {
        val name = file.substringBeforeLast('.').lowercase()
        return "omarchy" in name || "omakub" in name || Regex("(^|[-_])oma([-_]|$)").containsMatchIn(name)
    }
}
