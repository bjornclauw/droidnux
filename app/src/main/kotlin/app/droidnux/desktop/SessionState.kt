package app.droidnux.desktop

import android.content.Context
import java.io.File

/**
 * The session's state, written by the :desktop process and read by the Home.
 * One small file in one rename, so the Home never reads half of it.
 */
enum class SessionState(val key: String) {
    RUNNING("running"),
    PAUSED("paused"),
    STOPPED("stopped");

    companion object {
        private const val FILE = "session-state"

        /** The state last written, or null when no desktop has written one yet. */
        fun read(context: Context): SessionState? {
            val file = File(context.filesDir, FILE)
            if (!file.isFile) return null
            val value = runCatching { file.readText().trim() }.getOrNull()
            return entries.firstOrNull { it.key == value }
        }

        /** Replaces the state in one rename, for the Home's process to read whole. */
        fun write(context: Context, state: SessionState) {
            runCatching {
                val file = File(context.filesDir, FILE)
                val temp = File(context.filesDir, "$FILE.new")
                temp.writeText(state.key)
                temp.renameTo(file)
            }
        }
    }
}
