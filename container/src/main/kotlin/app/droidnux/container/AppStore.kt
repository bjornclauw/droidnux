package app.droidnux.container

import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream

/**
 * Linux apps the user adds to the desktop: apt scripts that install,
 * remove and search Debian's packages (and the few outside Debian, from
 * their vendor's repository), and what dpkg says is installed.
 */
object AppStore {

    /** Printed by [installScript] and [removeScript] when apt is done. */
    const val DONE_MARKER = "DROIDNUX_STORE_OK"

    /** Printed by [removeScript] instead of removing a package the desktop needs: the line ends with its name. */
    const val KEEP_MARKER = "DROIDNUX_STORE_KEEP"

    /** A Flathub app as a store package: "flatpak:org.kde.krita". */
    const val FLATPAK = "flatpak:"
    const val FLATHUB_REMOTE = "flathub"
    const val ARTCRAFT_REMOTE = "artcraft-oci"
    private const val ARTCRAFT_PREFIX = "ai.storyteller."
    private const val FLATHUB_REPO = "https://dl.flathub.org/repo/flathub.flatpakrepo"
    private const val ARTCRAFT_REPO = "https://getartcraft.com/artcraft-oci.flatpakrepo"
    const val FLATPAK_UPDATES_MARKER = "DROIDNUX_FLATPAK_UPDATES"
    const val APT_UPDATES_MARKER = "DROIDNUX_APT_UPDATES"
    const val UPDATE_CHECK_DONE = "DROIDNUX_UPDATE_CHECK_DONE"

    private fun flatpakIds(packages: List<String>) =
        packages.filter { it.startsWith(FLATPAK) }.map { it.removePrefix(FLATPAK) }.filter(::isFlatpakId)

    /** The Flatpak remote that has [id]: ArtCraft's own OCI remote for its suite, Flathub otherwise. */
    fun flatpakRemote(id: String) = if (id.startsWith(ARTCRAFT_PREFIX)) ARTCRAFT_REMOTE else FLATHUB_REMOTE

    fun isFlatpakId(id: String) = Regex("""[A-Za-z0-9_-]+(\.[A-Za-z0-9_-]+){2,}""").matches(id)

    /**
     * Flatpak's OCI authenticator is a session service: a private bus gives it one, with its own
     * output, so the service does not keep the job's output open after flatpak is done (which
     * would leave the store's progress waiting forever).
     */
    private val OCI_SESSION_BUS = """
        dbus-daemon --session --fork --print-address=1 --print-pid=1 > /tmp/.droidnux-flatpak-bus 2>/dev/null
        DBUS_SESSION_BUS_ADDRESS=${'$'}(sed -n 1p /tmp/.droidnux-flatpak-bus)
        DBUS_SESSION_BUS_PID=${'$'}(sed -n 2p /tmp/.droidnux-flatpak-bus)
        export DBUS_SESSION_BUS_ADDRESS
        trap 'kill "${'$'}DBUS_SESSION_BUS_PID" 2>/dev/null || true; rm -f /tmp/.droidnux-flatpak-bus' EXIT
    """.trimIndent()

    /**
     * Flathub and ArtCraft's apps, system-wide (the store runs as root), the remotes set up the
     * first time; then DroidNux's GL extension for their runtime (DesktopEnvironment's FLATPAK_GL).
     */
    private fun flatpakInstallScript(ids: List<String>, glScript: String): String {
        val artcraft = ids.filter { flatpakRemote(it) == ARTCRAFT_REMOTE }
        val flathub = ids.filter { flatpakRemote(it) == FLATHUB_REMOTE }
        return """
        $HEADER
        command -v flatpak > /dev/null || $APT install -y --no-install-recommends flatpak || { $APT update && $APT install -y --no-install-recommends flatpak; }
        flatpak remote-add --system --if-not-exists $FLATHUB_REMOTE $FLATHUB_REPO
        ${if (artcraft.isEmpty()) "" else "flatpak remote-add --system --if-not-exists $ARTCRAFT_REMOTE $ARTCRAFT_REPO"}
        ${if (artcraft.isEmpty()) "" else OCI_SESSION_BUS}
        # Not --noninteractive: that drops the "Installing 1/3… 45%" lines the store's progress reads.
        ${if (flathub.isEmpty()) "" else "flatpak install --system -y $FLATHUB_REMOTE ${flathub.joinToString(" ")} < /dev/null"}
        ${if (artcraft.isEmpty()) "" else "flatpak install --system -y $ARTCRAFT_REMOTE ${artcraft.joinToString(" ")} < /dev/null"}
        $glScript || true
        echo $DONE_MARKER
        """.trimIndent()
    }

    private fun flatpakUpdateScript(ids: List<String>, glScript: String): String {
        val artcraft = ids.any { flatpakRemote(it) == ARTCRAFT_REMOTE }
        return """
        $HEADER
        flatpak remote-add --system --if-not-exists $FLATHUB_REMOTE $FLATHUB_REPO || true
        ${if (artcraft) "flatpak remote-add --system --if-not-exists $ARTCRAFT_REMOTE $ARTCRAFT_REPO || true" else ""}
        ${if (artcraft) OCI_SESSION_BUS else ""}
        # Same format as install, so the store's progress keeps working for updates too.
        flatpak update --system -y ${ids.joinToString(" ")} < /dev/null
        $glScript || true
        echo $DONE_MARKER
        """.trimIndent()
    }

    /** A Debian app's packages only, upgraded together (never the rest of the desktop). */
    private fun aptUpdateScript(names: List<String>) = """
        $HEADER
        $APT update
        $APT install -y --only-upgrade --no-install-recommends ${names.joinToString(" ")}
        $APT clean
        echo $DONE_MARKER
    """.trimIndent()

    private fun flatpakRemoveScript(ids: List<String>) = """
        set -e
        flatpak uninstall --system --noninteractive -y ${ids.joinToString(" ")}
        flatpak uninstall --system --noninteractive -y --unused || true
        # Our GL extension is pinned (FLATPAK_GL): it goes with the last runtime of its branch.
        for b in ${'$'}(flatpak list --system --runtime --columns=application,branch | awk '${'$'}1 == "org.freedesktop.Platform.GL.droidnux" { print ${'$'}2 }'); do
            flatpak info --system org.freedesktop.Platform//${'$'}b > /dev/null 2>&1 && continue
            flatpak uninstall --system --noninteractive -y org.freedesktop.Platform.GL.droidnux//${'$'}b || true
            flatpak pin --system --remove runtime/org.freedesktop.Platform.GL.droidnux/${'$'}(flatpak --default-arch)/${'$'}b || true
        done
        echo $DONE_MARKER
    """.trimIndent()

    /** Vendor repositories, by the package that comes from them. */
    private val REPOSITORIES = mapOf("code" to "microsoft")

    /**
     * Microsoft's release key (fingerprint BC52 8686 B50D 79E3 39D3 721C EB3E 94AD BE12 29CF),
     * unarmored, where VS Code's own setup puts it: its postinst then keeps our source.
     */
    private const val MICROSOFT_KEY =
        "mQENBFYxWIwBCADAKoZhZlJxGNGWzqV+1OG1xiQeoowKhssGAKvd+buXCGISZJwTLXZqIcIiLP7pqdcZWtE9bSc7yBY2MalDp9Liu0Kek" +
            "ywQ6VVX1T72NPf5Ev6x6DLV7aVWsCzUAF+eb7DC9fPuFLEdxmOEYoPjzrQ7cCnSV4JQxAqhU4T6OjbvRazGl3agOeizPXmRljMtUUttHQZnRh" +
            "tlzkmwIrUivbfFPD+fEoHJ1+uIdfOzZX8/oKHKLe2jH632kvsNzJFlROVvGLYAk2WRcLu+RjjggixhwiB+Mu/A8Tf4V6b+YppS44q8EvVrM+Qv" +
            "Y7LNSOffSO6Slsy9oisGTdfE39nC7pVRABEBAAG0N01pY3Jvc29mdCAoUmVsZWFzZSBzaWduaW5nKSA8Z3Bnc2VjdXJpdHlAbWljcm9zb2Z0" +
            "LmNvbT6JATQEEwEIAB4FAlYxWIwCGwMGCwkIBwMCAxUIAwMWAgECHgECF4AACgkQ6z6Urb4SKc+P9gf/diY2900wvWEgV7iMgrtGzx79W/Pb" +
            "wWiOkKoD9sdzhARXWiP8Q5teL/t5TUH6TZ3BENboDjwr705jLLPwuEDtPI9jz4kvdT86JwwG6N8gnWM8Ldi56SdJEtXrzwtlB/Fe6tyfMT1E" +
            "/PrJfgALUG9MWTIJkc0GhRJoyPpGZ6YWSLGXnk4c0HltYKDFR7q4wtI84cBu4mjZHZbxIO6r8Cci+xxuJkpOTIpr4pdpQKpECM6x5SaT2gVn" +
            "scbN0PE19KK9nPsBxyK4wW0AvAhed2qldBPTipgzPhqB2gu0jSryil95bKrSmlYJd1Y1XfNHno5Dxfn5JwgySBIdWWvtOI05gw=="

    private val MICROSOFT_SETUP = """
        if [ ! -s /etc/apt/sources.list.d/vscode.sources ]; then
            apt-get install -y --no-install-recommends ca-certificates
            echo '$MICROSOFT_KEY' | base64 -d > /usr/share/keyrings/microsoft.gpg
            printf 'Types: deb\nURIs: https://packages.microsoft.com/repos/code\nSuites: stable\nComponents: main\nArchitectures: arm64\nSigned-By: /usr/share/keyrings/microsoft.gpg\n' \
                > /etc/apt/sources.list.d/vscode.sources
            apt-get update
        fi
    """.trimIndent()

    /** Translations installed along with a package, by the package (the language follows). */
    private val TRANSLATIONS = mapOf(
        "libreoffice-writer" to "libreoffice-l10n-",
        "thunderbird" to "thunderbird-l10n-",
    )

    // apt waits for a desktop install (or another store job) instead of failing on dpkg's lock.
    private const val APT = "apt-get -o DPkg::Lock::Timeout=600"

    private val HEADER = """
        set -e
        export DEBIAN_FRONTEND=noninteractive
        ${DesktopEnvironment.NO_SYSTEM_BUS}
        # A job cancelled halfway leaves packages unpacked but not set up.
        dpkg --configure -a
    """.trimIndent()

    /**
     * Guest shell script installing [packages] (Debian names), with their
     * translations for [language]; needs network. Ends with [DONE_MARKER].
     */
    fun installScript(packages: List<String>, language: String): String {
        flatpakIds(packages).takeIf { it.isNotEmpty() }?.let { return flatpakInstallScript(it, DesktopEnvironment.FLATPAK_GL_SCRIPT) }
        val names = packages.filter(::isPackageName)
        require(names.isNotEmpty()) { "no package to install" }
        val lang = language.takeIf { Regex("[a-z]{2,3}").matches(it) } ?: "en"
        val setup = names.mapNotNull { REPOSITORIES[it] }.distinct().joinToString("\n") {
            when (it) {
                "microsoft" -> MICROSOFT_SETUP
                else -> error(it)
            }
        }
        val translations = names.mapNotNull { TRANSLATIONS[it] }.distinct().joinToString(" ") { "$it$lang" }
        val list = names.joinToString(" ")
        return """
        $HEADER
        $setup
        # Lists from the desktop install can be old: the mirror no longer has those versions.
        $APT install -y --no-install-recommends $list || { $APT update && $APT install -y --no-install-recommends $list; }
        for t in $translations; do
            if apt-cache show ${'$'}t > /dev/null 2>&1; then $APT install -y --no-install-recommends ${'$'}t; fi
        done
        $APT clean
        echo $DONE_MARKER
        """.trimIndent()
    }

    /**
     * Guest shell script updating [packages]: Flatpak apps from their own remote, or a Debian
     * item's packages (never a full system upgrade). Ends with [DONE_MARKER].
     */
    fun updateScript(packages: List<String>): String {
        flatpakIds(packages).takeIf { it.isNotEmpty() }?.let { return flatpakUpdateScript(it, DesktopEnvironment.FLATPAK_GL_SCRIPT) }
        val names = packages.filter(::isPackageName)
        require(names.isNotEmpty()) { "no package to update" }
        return aptUpdateScript(names)
    }

    /**
     * Lists installed Flatpak apps with updates and Debian packages apt would upgrade. A full
     * `apt upgrade` is deliberately not used: it would update the desktop itself.
     */
    fun updateCheckScript() = """
        export DEBIAN_FRONTEND=noninteractive
        if command -v flatpak > /dev/null 2>&1; then
            flatpak remote-add --system --if-not-exists $FLATHUB_REMOTE $FLATHUB_REPO || true
            if flatpak list --app --columns=application 2>/dev/null | grep -q '^$ARTCRAFT_PREFIX'; then
                flatpak remote-add --system --if-not-exists $ARTCRAFT_REMOTE $ARTCRAFT_REPO || true
            fi
            flatpak update --appstream > /dev/null 2>&1 || true
            echo $FLATPAK_UPDATES_MARKER
            flatpak remote-ls --system --updates --columns=application 2>/dev/null || true
        else
            echo $FLATPAK_UPDATES_MARKER
        fi
        echo $APT_UPDATES_MARKER
        $APT update -qq > /dev/null 2>&1 || true
        $APT -s upgrade 2>/dev/null | awk '${'$'}1 == "Inst" { print ${'$'}2 }' | cut -d: -f1 || true
        echo $UPDATE_CHECK_DONE
    """.trimIndent()

    /** The apt long description of [pkg], for apps whose catalog entry has none. */
    fun descriptionScript(pkg: String): String {
        require(isPackageName(pkg)) { "not a package name" }
        return "apt-cache show $pkg 2>/dev/null"
    }

    /** The first `Description:` field in apt-cache's [output], including its long lines. */
    fun parseDescription(output: String): String {
        val lines = output.lineSequence().toList()
        val start = lines.indexOfFirst { it.startsWith("Description:") }
        if (start < 0) return ""
        val text = mutableListOf(lines[start].substringAfter("Description:").trim())
        for (i in start + 1 until lines.size) {
            val line = lines[i]
            if (line.isBlank() || !line.startsWith(" ")) break
            text += line.trim().let { if (it == ".") "" else it }
        }
        return text.joinToString("\n").trim()
    }

    /** The installed and candidate versions apt has for [pkg]. */
    fun versionsScript(pkg: String): String {
        require(isPackageName(pkg)) { "not a package name" }
        return "apt-cache policy $pkg 2>/dev/null"
    }

    fun parseVersions(output: String): Pair<String?, String?> {
        var installed: String? = null
        var candidate: String? = null
        for (line in output.lineSequence()) {
            val text = line.trim()
            when {
                text.startsWith("Installed:") -> installed = text.substringAfter("Installed:").trim().takeIf { it != "(none)" }
                text.startsWith("Candidate:") -> candidate = text.substringAfter("Candidate:").trim().takeIf { it != "(none)" }
            }
        }
        return installed to candidate
    }

    /** The installed and remote versions of a Flatpak app, as two lines. */
    fun flatpakVersionsScript(id: String): String {
        require(isFlatpakId(id)) { "not a Flatpak app id" }
        return """
            flatpak info --system $id 2>/dev/null | sed -n 's/^ *Version: *//p' | head -1
            flatpak remote-info --system ${flatpakRemote(id)} $id 2>/dev/null | sed -n 's/^ *Version: *//p' | head -1
        """.trimIndent()
    }

    fun parseFlatpakVersions(output: String): Pair<String?, String?> {
        val lines = output.lineSequence().toList()
        return lines.getOrNull(0)?.takeIf { it.isNotBlank() } to lines.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    /** GitHub release notes as plain lines: decoded entities, no Markdown headings, links or bold. */
    fun formatReleaseNotes(text: String): String = decodeEntities(text)
        .replace(Regex("(?m)^#{1,6}\\s*"), "")
        .replace(Regex("(?m)^\\s*[*+-]\\s+"), "• ")
        .replace(Regex("\\[([^]]+)]\\(([^)]+)\\)")) { it.groupValues[1] }
        .replace("**", "")
        .replace(Regex("\\n{3,}"), "\n\n")
        .trim()

    private fun decodeEntities(text: String) = text
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("&#(\\d+);")) { match ->
            match.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: match.value
        }
        .replace(Regex("&#[xX]([0-9a-fA-F]+);")) { match ->
            match.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: match.value
        }

    /** The Flatpak app ids and Debian package names of [output]; [valid] is false when the check did not finish. */
    data class StoreUpdates(val flatpak: Set<String>, val apt: Set<String>, val valid: Boolean) {        /** This, without what updating [packages] fixed. */
        fun without(packages: List<String>) = copy(
            flatpak = flatpak - packages.filter { it.startsWith(FLATPAK) }.map { it.removePrefix(FLATPAK) }.toSet(),
            apt = apt - packages.filterNot { it.startsWith(FLATPAK) }.map { it.substringBefore(':') }.toSet(),
        )
    }

    /** [updates] in [updateCheckScript]'s format, which [parseStoreUpdates] reads back. */
    fun formatStoreUpdates(updates: StoreUpdates) = buildString {
        appendLine(FLATPAK_UPDATES_MARKER)
        updates.flatpak.sorted().forEach { appendLine(it) }
        appendLine(APT_UPDATES_MARKER)
        updates.apt.sorted().forEach { appendLine(it) }
        appendLine(UPDATE_CHECK_DONE)
    }

    /** An ArtCraft/GitHub release: [tag] ("v0.23.1"), [version] ("0.23.1"), its arm64 .deb [url] and release notes. */
    data class Release(val tag: String, val version: String, val url: String, val notes: String = "")

    /**
     * The latest GitHub release of [repo] with the arm64 .deb of [slug]; null when GitHub cannot
     * be read (offline, rate limited) or the release has no tag.
     */
    fun latestRelease(repo: String, slug: String): Release? = try {
        val text = open("https://api.github.com/repos/$repo/releases/latest").use { it.bufferedReader().readText() }
        val json = org.json.JSONObject(text)
        val tag = json.optString("tag_name").takeIf { it.isNotEmpty() }
        if (tag == null) null else {
            val version = tag.removePrefix("v")
            Release(tag, version, releaseAssetUrl(repo, slug, tag, version), json.optString("body"))
        }
    } catch (_: IOException) {
        null
    } catch (_: org.json.JSONException) {
        null
    }

    /** The release asset's URL: the .deb ArtCraft builds for arm64. */
    fun releaseAssetUrl(repo: String, slug: String, tag: String, version: String = tag.removePrefix("v")) =
        "https://github.com/$repo/releases/download/$tag/$slug-$version-linux-aarch64.deb"

    /** True when [latest] is newer than [installed]; the .deb revision ("-1") does not matter. */
    fun isNewer(latest: String, installed: String): Boolean {
        fun parts(version: String) =
            version.removePrefix("v").substringBefore('-').split('.').map { it.takeWhile(Char::isDigit).toIntOrNull() ?: 0 }
        val a = parts(latest)
        val b = parts(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** The version dpkg has installed for [pkg], or null when it is not installed. */
    fun installedVersion(rootfs: File, pkg: String): String? {
        val status = guestFile(rootfs, "var/lib/dpkg/status") ?: return null
        var current = false
        var version: String? = null
        status.useLines { lines ->
            for (line in lines) {
                when {
                    line.startsWith("Package: ") -> current = line.substringAfter("Package: ").trim() == pkg
                    current && line.startsWith("Version: ") -> {
                        version = line.substringAfter("Version: ").trim()
                        return@useLines
                    }
                    current && line.isEmpty() -> return@useLines
                }
            }
        }
        return version
    }

    /** Installs the downloaded [path] (a .deb in the guest), upgrading it when already installed. */
    fun localDebInstallScript(path: String) = """
        $HEADER
        $APT install -y --no-install-recommends $path
        echo $DONE_MARKER
    """.trimIndent()

    fun parseStoreUpdates(output: String): StoreUpdates {
        val flatpak = mutableSetOf<String>()
        val apt = mutableSetOf<String>()
        var section = 0
        var valid = false
        for (line in output.lineSequence()) {
            when (line) {
                FLATPAK_UPDATES_MARKER -> section = 1
                APT_UPDATES_MARKER -> section = 2
                UPDATE_CHECK_DONE -> valid = true
                else -> when (section) {
                    1 -> if (isFlatpakId(line)) flatpak += line
                    2 -> line.substringBefore(':').takeIf(::isPackageName)?.let { apt += it }
                }
            }
        }
        return StoreUpdates(flatpak, apt, valid)
    }

    /**
     * Guest shell script removing [packages] and what only they needed.
     * Refuses (with [KEEP_MARKER]) when that would take any of [keep] away.
     */
    fun removeScript(packages: List<String>, keep: List<String>): String {
        flatpakIds(packages).takeIf { it.isNotEmpty() }?.let { return flatpakRemoveScript(it) }
        val list = packages.filter(::isPackageName).joinToString(" ")
        require(list.isNotEmpty()) { "no package to remove" }
        return """
        $HEADER
        for p in ${'$'}($APT -s remove $list | awk '${'$'}1 == "Remv" { print ${'$'}2 }'); do
            case " ${keep.joinToString(" ")} " in *" ${'$'}p "*) echo "$KEEP_MARKER ${'$'}p"; exit 1 ;; esac
        done
        $APT remove -y $list
        $APT autoremove -y
        echo $DONE_MARKER
        """.trimIndent()
    }

    /** A package found by [searchCommand]. */
    data class Found(val name: String, val summary: String)

    /** Command searching Debian's packages for all the words of [query] (see [parseSearch]); null if nothing to search. */
    fun searchCommand(query: String): String? {
        val words = query.lowercase().split(' ').map { word -> word.filter { it.isLetterOrDigit() || it in "+-." } }
            .filter { it.length >= 2 }
        if (words.isEmpty()) return null
        val terms = words.joinToString(" ") { "'$it'" }
        // Name matches first, then descriptions; one line per package.
        return "{ apt-cache search --names-only $terms; apt-cache search $terms; } | awk '!seen[${'$'}1]++' | head -n 400"
    }

    /** The apps among [searchCommand]'s output: libraries, data and translations left out. */
    fun parseSearch(output: String): List<Found> = output.lineSequence().mapNotNull { line ->
        val name = line.substringBefore(" - ", "")
        if (!isPackageName(name) || NOT_APPS.containsMatchIn(name)) return@mapNotNull null
        Found(name, line.substringAfter(" - ").trim())
    }.take(MAX_FOUND).toList()

    private val NOT_APPS = Regex("""^lib|-(dev|doc|dbg|dbgsym|data|common|l10n|help|locale|i18n)(-|$)|^(fonts|gir1\.2|golang|node|python3?|ruby|r-cran|texlive)-""")
    private const val MAX_FOUND = 60

    /** Debian's AppStream icons, one "<package>_<icon>.png" for each app it has metadata for (AppCatalog's apps). */
    private const val ICONS_URL = "https://appstream.debian.org/data/trixie/main/icons-128x128.tar.gz"

    /** Icons Debian's archive lacks (or has only for a part of the app), from Flathub, by store icon name. */
    private val FLATHUB_ICONS = mapOf(
        "code" to "com.visualstudio.code",
        "darktable" to "org.darktable.Darktable",
        "libreoffice" to "org.libreoffice.LibreOffice",
    )

    private const val ICONS_DONE = ".done"

    /**
     * Downloads the store's icons into [dir] as "<name>.png" (blocking; about 11 MB, once).
     * Throws if a download fails: the icons already saved stay and the next call goes on.
     */
    fun downloadIcons(dir: File) {
        if (File(dir, ICONS_DONE).exists()) return
        dir.mkdirs()
        open(ICONS_URL).use { input ->
            TarArchiveInputStream(GZIPInputStream(input.buffered())).use { tar ->
                while (true) {
                    val entry = tar.nextEntry ?: break
                    val name = entry.name.substringAfterLast('/').substringBefore('_')
                    // The first icon of a package is its app's (libreoffice-writer has one per package).
                    if (entry.isFile && isPackageName(name) && !File(dir, "$name.png").exists()) save(tar, File(dir, "$name.png"))
                }
            }
        }
        for ((name, id) in FLATHUB_ICONS) {
            open("https://dl.flathub.org/repo/appstream/aarch64/icons/128x128/$id.png").use { save(it, File(dir, "$name.png")) }
        }
        File(dir, ICONS_DONE).createNewFile()
    }

    internal fun open(url: String): InputStream = connection(url).inputStream

    private fun connection(url: String): HttpURLConnection {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        // GitHub's API refuses requests without one; the others do not mind.
        connection.setRequestProperty("User-Agent", "DroidNux")
        if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("HTTP ${connection.responseCode}: $url")
        return connection
    }

    /** Downloads [url] into [file] (blocking), reporting bytes read and the total when known. */
    fun download(url: String, file: File, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, "${file.name}.part")
        val connection = connection(url)
        try {
            val total = connection.contentLengthLong
            connection.inputStream.use { input ->
                temp.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        onProgress(done, total)
                    }
                }
            }
        } finally {
            connection.disconnect()
        }
        if (!temp.renameTo(file)) throw IOException("cannot write ${file.name}")
    }

    /** The SHA-256 of [file], lowercase hexadecimal. */
    fun sha256(file: File): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * True when [file] matches the release's `SHA256SUMS.txt`, or when that file is absent or does
     * not list the asset (some releases do not publish it). False only on a real mismatch.
     */
    fun verifyRelease(file: File, release: Release): Boolean {
        val asset = release.url.substringAfterLast('/')
        val sumsUrl = release.url.substringBeforeLast('/') + "/SHA256SUMS.txt"
        val sums = runCatching { open(sumsUrl).use { it.bufferedReader().readText() } }.getOrNull() ?: return true
        val expected = sums.lineSequence().mapNotNull { line ->
            val parts = line.trim().split(Regex("\\s+"))
            if (parts.size == 2 && parts[1].removePrefix("*") == asset) parts[0] else null
        }.firstOrNull() ?: return true
        return expected.equals(sha256(file), ignoreCase = true)
    }

    // Through a temporary file: a half-written icon is never read.
    private fun save(input: InputStream, file: File) {
        val temp = File(file.parentFile, "${file.name}.part")
        temp.outputStream().use { input.copyTo(it) }
        temp.renameTo(file)
    }

    /** Packages dpkg has installed in [rootfs], read from its status file, and Flatpak's apps as [FLATPAK] ones. */
    fun installedPackages(rootfs: File): Set<String> {
        val installed = HashSet<String>()
        for (dir in flatpakAppDirs(rootfs)) {
            dir.list()?.filter(::isFlatpakId)?.mapTo(installed) { FLATPAK + it }
        }
        val status = guestFile(rootfs, "var/lib/dpkg/status") ?: return installed
        var name = ""
        status.forEachLine { line ->
            when {
                line.startsWith("Package: ") -> name = line.substring(9).trim()
                line == "Status: install ok installed" -> installed += name
            }
        }
        return installed
    }

    /**
     * The desktop id of the first shown launcher [pkg] installs ("org.gimp.GIMP"), or else one of its
     * dependencies does (keepassxc is only a dependency on keepassxc-full).
     */
    fun desktopId(rootfs: File, pkg: String): String? =
        if (pkg.startsWith(FLATPAK)) pkg.removePrefix(FLATPAK).takeIf(::isFlatpakId) else launcherOf(rootfs, pkg)
            ?: dependencies(rootfs, pkg).firstNotNullOfOrNull { launcherOf(rootfs, it) }

    /** The packages [pkg] depends on, from dpkg's status file. */
    private fun dependencies(rootfs: File, pkg: String): List<String> {
        val status = guestFile(rootfs, "var/lib/dpkg/status") ?: return emptyList()
        var current = ""
        status.useLines { lines ->
            for (line in lines) {
                if (line.startsWith("Package: ")) current = line.substring(9).trim()
                if (current == pkg && line.startsWith("Depends: ")) {
                    return line.substring(9).split(',').map { it.trim().substringBefore(' ').substringBefore(':') }
                }
            }
        }
        return emptyList()
    }

    private fun launcherOf(rootfs: File, pkg: String): String? {
        if (!isPackageName(pkg)) return null
        val list = guestFile(rootfs, "var/lib/dpkg/info/$pkg.list") ?: guestFile(rootfs, "var/lib/dpkg/info/$pkg:arm64.list")
            ?: return null
        val ids = list.useLines { lines -> lines.mapNotNull { LAUNCHER.matchEntire(it)?.groupValues?.get(1) }.toList() }
        // VS Code's URL handler and the like are hidden launchers.
        return ids.firstOrNull { id ->
            guestFile(rootfs, "usr/share/applications/$id.desktop")?.useLines { lines -> lines.none { it.trim() == "NoDisplay=true" } } == true
        } ?: ids.firstOrNull()
    }

    private val LAUNCHER = Regex("""/usr/share/applications/([A-Za-z0-9._-]+)\.desktop""")

    /** Where Flatpak keeps its apps: system-wide and in each user's home. */
    private fun flatpakAppDirs(rootfs: File): List<File> {
        val homes = guestDir(rootfs, "home")?.listFiles().orEmpty().map { "home/${it.name}/.local/share/flatpak/app" }
        return (listOf("var/lib/flatpak/app") + homes).mapNotNull { guestDir(rootfs, it) }
    }

    private fun guestDir(rootfs: File, path: String): File? =
        File(rootfs.canonicalFile, path).takeIf { it.isDirectory && it.canonicalPath == it.path }

    // Read only real files inside the rootfs, never through a guest link.
    private fun guestFile(rootfs: File, path: String): File? =
        File(rootfs.canonicalFile, path).takeIf { it.isFile && it.canonicalPath == it.path }

    fun isPackageName(name: String) = Regex("[a-z0-9][a-z0-9+.-]+").matches(name)
}
