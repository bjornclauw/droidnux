package app.droidnux.container

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppStoreUpdatesTest {

    @Test
    fun listsTheAppsAndPackagesWithUpdates() {
        val output = """
            DROIDNUX_FLATPAK_UPDATES
            ai.storyteller.photocraft
            org.kde.krita
            DROIDNUX_APT_UPDATES
            libfoo:arm64
            gimp
            DROIDNUX_UPDATE_CHECK_DONE
        """.trimIndent()
        val updates = AppStore.parseStoreUpdates(output)
        assertEquals(setOf("ai.storyteller.photocraft", "org.kde.krita"), updates.flatpak)
        assertEquals(setOf("libfoo", "gimp"), updates.apt)
        assertTrue(updates.valid)
    }

    @Test
    fun anInterruptedCheckIsNotValid() {
        val updates = AppStore.parseStoreUpdates("DROIDNUX_FLATPAK_UPDATES\norg.kde.krita")
        assertFalse(updates.valid)
        assertEquals(setOf("org.kde.krita"), updates.flatpak)
        assertEquals(emptySet<String>(), updates.apt)
    }

    @Test
    fun savesAndReadsBackTheUpdates() {
        val updates = AppStore.StoreUpdates(setOf("org.kde.krita", "ai.storyteller.photocraft"), setOf("gimp"), true)
        assertEquals(updates, AppStore.parseStoreUpdates(AppStore.formatStoreUpdates(updates)))
    }

    @Test
    fun forgetsWhatAnUpdateFixed() {
        val updates = AppStore.StoreUpdates(
            setOf("ai.storyteller.photocraft", "org.kde.krita"),
            setOf("gimp", "libfoo"),
            true,
        )
        val after = updates.without(listOf("flatpak:ai.storyteller.photocraft", "gimp"))
        assertEquals(setOf("org.kde.krita"), after.flatpak)
        assertEquals(setOf("libfoo"), after.apt)
        assertTrue(after.valid)
    }

    @Test
    fun comparesReleaseAndDebVersions() {
        assertFalse(AppStore.isNewer("0.23.1", "0.23.1-1"))
        assertFalse(AppStore.isNewer("0.23.0", "0.23.1-1"))
        assertFalse(AppStore.isNewer("v0.23.1", "0.23.1"))
        assertTrue(AppStore.isNewer("0.23.2", "0.23.1-1"))
        assertTrue(AppStore.isNewer("1.0.0", "0.99.9"))
    }

    @Test
    fun buildsTheReleaseAssetUrl() {
        assertEquals(
            "https://github.com/storytold/photocraft/releases/download/v0.23.1/photocraft-0.23.1-linux-aarch64.deb",
            AppStore.releaseAssetUrl("storytold/photocraft", "photocraft", "v0.23.1"),
        )
    }

    @Test
    fun installsADownloadedDeb() {
        val script = AppStore.localDebInstallScript("/tmp/droidnux-store-photocraft.deb")
        assertTrue(script.contains("/tmp/droidnux-store-photocraft.deb"))
        assertTrue(script.contains("install -y --no-install-recommends"))
        assertTrue(script.contains(AppStore.DONE_MARKER))
    }

    @Test
    fun artcraftAppsComeFromTheirOwnRemote() {
        assertEquals(AppStore.ARTCRAFT_REMOTE, AppStore.flatpakRemote("ai.storyteller.photocraft"))
        assertEquals(AppStore.FLATHUB_REMOTE, AppStore.flatpakRemote("org.kde.krita"))
    }

    @Test
    fun installsArtCraftFromItsRemote() {
        val script = AppStore.installScript(listOf("flatpak:ai.storyteller.photocraft"), "en")
        assertTrue(script.contains("flatpak remote-add --system --if-not-exists artcraft-oci"))
        assertTrue(script.contains("flatpak install --system -y artcraft-oci ai.storyteller.photocraft"))
        assertTrue(script.contains("dbus-daemon --session --fork"))
        assertTrue(script.contains("export DBUS_SESSION_BUS_ADDRESS"))
        assertFalse(script.contains("flatpak install --system -y flathub ai.storyteller.photocraft"))
    }

    @Test
    fun installsFlathubAppsWithoutTheOciAuthenticator() {
        val script = AppStore.installScript(listOf("flatpak:org.kde.krita"), "en")
        assertTrue(script.contains("flatpak install --system -y flathub org.kde.krita"))
        assertFalse(script.contains("artcraft-oci"))
        assertFalse(script.contains("dbus-daemon --session"))
    }

    @Test
    fun updatesOnlyTheItemsPackages() {
        val flatpak = AppStore.updateScript(listOf("flatpak:ai.storyteller.photocraft"))
        assertTrue(flatpak.contains("flatpak update --system -y ai.storyteller.photocraft"))
        assertTrue(flatpak.contains("dbus-daemon --session --fork"))

        val flathub = AppStore.updateScript(listOf("flatpak:org.kde.krita"))
        assertFalse(flathub.contains("dbus-daemon --session"))

        val apt = AppStore.updateScript(listOf("gimp", "libfoo"))
        assertTrue(
            apt.contains(
                "apt-get -o DPkg::Lock::Timeout=600 install -y --only-upgrade --no-install-recommends gimp libfoo",
            ),
        )
        assertFalse(apt.lines().any { it.trim() == "apt-get -o DPkg::Lock::Timeout=600 upgrade -y" })
    }
}
