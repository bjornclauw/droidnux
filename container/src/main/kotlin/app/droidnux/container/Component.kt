package app.droidnux.container

import app.droidnux.container.Archive.deleteRecursivelyForce
import app.droidnux.container.Archive.readTextOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * A piece of the guest that DroidNux builds and ships separately from the APK
 * (built in CI from guest/<id>, published as a GitHub release), unpacked
 * into its own directory of the rootfs.
 *
 * Hardcoded for now; it will move to the :components manifest.
 */
data class Component(
    val id: String,
    val version: String,
    val url: String,
    val sha256: String,
    val sizeBytes: Long,
    /** Absolute guest path the archive's contents go to. */
    val guestPath: String,
    /** Guest shell script run as root after unpacking; the install fails if it does. */
    val setup: String? = null,
) {
    companion object {
        private const val RELEASES = "https://github.com/RickyTr99/droidnux/releases/download"

        /** Mesa is published on the fork until the 26.3.1 build has an upstream release. */
        private const val MESA_RELEASES = "https://github.com/bjornclauw/droidnux/releases/download"

        /** Turnip (Vulkan on Adreno through KGSL), Zink (OpenGL on Vulkan), GBM (KWin) and the VA-API driver: guest/mesa, guest/va. */
        val MESA = Component(
            id = "mesa",
            version = "26.3.1-dn1",
            url = "$MESA_RELEASES/mesa-26.3.1-dn1/droidnux-mesa-26.3.1-dn1-arm64.tar.xz",
            sha256 = "67965103247c9b8d793a6fb2a6dafd173fa974b638619125bdfa8fcbdbb264b3",
            sizeBytes = 5_293_036,
            guestPath = DesktopEnvironment.MESA_PREFIX,
        )

        /** KSvg and KIconThemes with fewer file lookups, KWin passing on the scroll source, taking the backlight, giving its pointer settings and turning its output, and system monitor plugins for Android: guest/plasma. */
        val PLASMA = Component(
            id = "plasma",
            version = "6.13.0-dn13",
            url = "$RELEASES/plasma-6.13.0-dn13/droidnux-plasma-6.13.0-dn13-arm64.tar.xz",
            sha256 = "ec0ddc1cabdadfcb954cd1af50b619d5e46912d42cec2c1583f27b6b93f28c04",
            sizeBytes = 2_131_624,
            guestPath = DesktopEnvironment.PLASMA_PREFIX,
        )

        val ALL = listOf(MESA, PLASMA)

        /** [MESA] as Flatpak's GL extension, one per Freedesktop runtime branch (guest/mesa/flatpak.sh): the session installs it. */
        val FLATPAK_GL = listOf(
            FlatpakExtension(
                "25.08", "$MESA_RELEASES/mesa-26.3.1-dn1/droidnux-mesa-26.3.1-dn1-flatpak-25.08-arm64.flatpak",
                "1e323bec756500cd88f4e21b70aaa75643001fe7ed8c4e48495fc530f6cf0db4",
            ),
            FlatpakExtension(
                "26.08", "$MESA_RELEASES/mesa-26.3.1-dn1/droidnux-mesa-26.3.1-dn1-flatpak-26.08-arm64.flatpak",
                "6551025edc59930597b5cdd3d66c17e82b69a875f370886337eb711fdb8412a2",
            ),
        )
    }
}

/** A Flatpak bundle of the extension for runtime [branch], at [url]. */
data class FlatpakExtension(val branch: String, val url: String, val sha256: String)

/** Installs [Component]s into a rootfs, replacing older versions atomically. */
class ComponentInstaller(private val downloadDir: File) {

    fun installedVersion(rootfs: File, component: Component): String? =
        File(dir(rootfs, component), MARKER).readTextOrNull()?.lineSequence()?.firstOrNull()

    fun isInstalled(rootfs: File, component: Component): Boolean =
        File(dir(rootfs, component), MARKER).readTextOrNull()?.lines()?.getOrNull(1) == component.sha256

    /** [setup] runs with the new version in place; if it throws, the version that was there comes back. */
    suspend fun install(rootfs: File, component: Component, onProgress: (InstallProgress) -> Unit, setup: suspend () -> Unit = {}) =
        withContext(Dispatchers.IO) {
            val archive = File(downloadDir, "${component.sha256}.tar.xz")
            Archive.download(component.url, component.sha256, component.sizeBytes, archive, onProgress)
            val target = dir(rootfs, component)
            val staging = File(target.parentFile, ".${target.name}.partial")
            staging.deleteRecursivelyForce()
            staging.mkdirs()
            Archive.extract(archive, Archive.Compression.XZ, staging, onProgress)
            File(staging, MARKER).writeText("${component.version}\n${component.sha256}\n")
            replace(target, staging, setup)
            archive.delete()
        }

    /** Puts [staging] in [target]'s place, keeping the old [target] aside until [setup] is done. */
    internal suspend fun replace(target: File, staging: File, setup: suspend () -> Unit) {
        val old = File(target.parentFile, ".${target.name}.old")
        // Left by an install the app died in: the old version if its move back never happened.
        if (old.exists() && !target.exists()) old.renameTo(target)
        old.deleteRecursivelyForce()
        // Running guest processes keep the files they have open or mapped.
        if (target.exists() && !target.renameTo(old)) throw InstallException("Cannot move $target away")
        try {
            if (!staging.renameTo(target)) throw InstallException("Cannot move $staging into $target")
            setup()
        } catch (e: Throwable) {
            target.deleteRecursivelyForce()
            old.renameTo(target)
            throw e
        }
        old.deleteRecursivelyForce()
    }

    /** The component's directory, refusing guest symlinks on the way (they point at host paths). */
    private fun dir(rootfs: File, component: Component): File {
        val dir = File(rootfs, component.guestPath.removePrefix("/"))
        var parent = dir.parentFile
        while (parent != null && parent != rootfs) {
            if (java.nio.file.Files.isSymbolicLink(parent.toPath())) {
                throw InstallException("${component.guestPath} goes through a symlink in the rootfs")
            }
            parent = parent.parentFile
        }
        return dir
    }

    private companion object {
        const val MARKER = ".droidnux-component"
    }
}
