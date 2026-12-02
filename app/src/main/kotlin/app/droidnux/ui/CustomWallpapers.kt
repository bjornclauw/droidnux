package app.droidnux.ui

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The user's uploaded wallpapers, kept in the app's files and shown in the gallery. */
object CustomWallpapers {
    const val THEME = "Uploads"
    private const val DIR = "wallpapers/uploads"
    private const val DEFAULT_TITLE = "Uploaded image"
    private const val MAX_UPLOAD_BYTES = 25L * 1024 * 1024
    private val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "heic", "heif")

    fun directory(context: Context): File = File(context.filesDir, DIR).apply { mkdirs() }

    fun file(context: Context, background: OmarchyBackground): File = File(directory(context), background.file)

    fun list(context: Context): List<OmarchyBackground> {
        val files = directory(context).listFiles().orEmpty()
        val images = files.filter { it.isFile && it.length() > 0 && it.extension.lowercase() in EXTENSIONS }
        val bases = images.map { it.nameWithoutExtension }.toSet()
        // Drop leftovers from a half-finished removal and titles with no image.
        files.filter {
            it.name.endsWith(".removed") || (it.extension == "title" && it.nameWithoutExtension !in bases)
        }.forEach { it.delete() }
        return images.sortedByDescending { it.lastModified() }.map { background(it) }
    }

    suspend fun add(context: Context, uri: Uri): Result<OmarchyBackground> = withContext(Dispatchers.IO) {
        runCatching {
            val display = displayName(context, uri).orEmpty()
            val title = display.substringBeforeLast('.').trim().ifEmpty { DEFAULT_TITLE }
            val extension = display.substringAfterLast('.', "jpg").lowercase().takeIf { it in EXTENSIONS } ?: "jpg"
            val base = UUID.randomUUID().toString().replace("-", "")
            val file = File(directory(context), "$base.$extension")
            try {
                context.contentResolver.openInputStream(uri).use { input ->
                    requireNotNull(input) { "cannot read image" }
                    file.outputStream().use { output -> copyCapped(input, output) }
                }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(file.path, bounds)
                if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("not an image")
                File(file.parentFile, "$base.title").writeText(title)
                background(file)
            } catch (e: Exception) {
                file.delete()
                File(file.parentFile, "$base.title").delete()
                throw e
            }
        }
    }

    fun remove(context: Context, background: OmarchyBackground): Boolean {
        val file = file(context, background)
        val base = file.nameWithoutExtension
        val title = File(file.parentFile, "$base.title")
        if (!file.exists()) {
            title.delete()
            return true
        }
        // Rename out of the gallery first; deleting can wait until the next load.
        val hidden = File(file.parentFile, "${file.name}.removed")
        if (!file.renameTo(hidden)) {
            runCatching {
                file.copyTo(hidden, overwrite = true)
                file.delete()
            }
        }
        if (file.exists()) return false
        hidden.delete()
        title.delete()
        return true
    }

    private fun background(file: File): OmarchyBackground {
        val base = file.nameWithoutExtension
        val title = runCatching {
            File(file.parentFile, "$base.title").takeIf { it.isFile }?.readText()?.trim()
        }.getOrNull()?.takeIf { it.isNotEmpty() } ?: DEFAULT_TITLE
        return OmarchyBackground(
            theme = THEME,
            file = file.name,
            path = "",
            sha = base,
            version = "upload",
            custom = true,
            title = title,
        )
    }

    private fun copyCapped(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= MAX_UPLOAD_BYTES) { "image is larger than 25 MB" }
            output.write(buffer, 0, read)
        }
    }

    private fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
