# Where the Apps store gets its packages

Every item in the Apps store resolves to one of the sources below. The source decides how the
package is installed, how updates are found, and where its metadata and icon come from.

| Source | Used for | Install | Updates |
| --- | --- | --- | --- |
| Debian archive (`deb.debian.org`) | Most store apps and tools | `apt-get install` | `apt-get install --only-upgrade <packages>` |
| Microsoft repository (`packages.microsoft.com`) | Visual Studio Code | `apt-get install` after adding the repository | `apt-get install --only-upgrade code` |
| Flathub (`dl.flathub.org`) | Flatpak apps | `flatpak install --system flathub <id>` | `flatpak update --system <id>` |
| GitHub releases (`github.com/storytold/*`) | The 17 ArtCraft apps | Download `<app>-<version>-linux-aarch64.deb`, then `apt-get install ./file.deb` | Check `/releases/latest`, download the newer arm64 `.deb`, install it |
| GitHub releases (`github.com/bherbruck/solidcraft`) | SolidCraft | Same as ArtCraft | Same as ArtCraft |
| ArtCraft OCI Flatpak remote (`getartcraft.com/artcraft-oci.flatpakrepo`) | Retained for the ArtCraft Flatpak builds; not used by the current catalog | `flatpak install --system artcraft-oci <id>` | `flatpak update --system <id>` |

“Missing” from the quick list of sources was the **GitHub direct-release** path used by ArtCraft
and SolidCraft. The **ArtCraft OCI Flatpak remote** is a second ArtCraft source kept in the code
but not used by the store entries.

## Debian archive

- Catalog: Debian's AppStream metadata (`appstream.debian.org`), downloaded as DEP-11.
- Install/remove: apt. Dependencies and translations are handled by apt.
- Updates: `apt-get update`, then per app `apt-get install --only-upgrade <packages>`. The store
  never runs a full `apt-get upgrade`.
- Icons: Debian's AppStream icon archive.
- Verification: apt's normal Release/InRelease signatures.

## Microsoft repository

- Used only by Visual Studio Code.
- The store adds Microsoft's key and `packages.microsoft.com/repos/code` on first install
  (`AppStore.MICROSOFT_SETUP`), then uses apt.
- Updates use the same per-package apt path.
- Icons: the store's Flathub icon fallback for `code`.

## Flathub

- Install: `flatpak remote-add --system --if-not-exists flathub …`, then
  `flatpak install --system -y flathub <id>`.
- Updates: `flatpak update --system -y <id>`.
- The store adds DroidNux's GL extension for the app's runtime after install.
- Catalog and screenshots: Flathub's AppStream metadata.
- Icons: `dl.flathub.org/repo/appstream/aarch64/icons/128x128/<id>.png`.
- Verification: Flatpak's signed OSTree metadata and commits.
- Android status: the sandbox blockers and the plan to make Flathub launch are in
  [Flathub on Android](../research/flathub-on-android.md).

## GitHub direct releases (ArtCraft and SolidCraft)

- The store's source pill says **GitHub** for these apps. ArtCraft remains the developer; the
  ArtCraft OCI remote below is the separate Flatpak source.
- Catalog: a small built-in list in `ReleaseCatalog.kt` (repository, package name, category,
  icon and source label).
- Install: the store reads `https://api.github.com/repos/<repo>/releases/latest`, downloads
  `<app>-<version>-linux-aarch64.deb` from the release, and installs it with apt.
- Updates: the latest release tag is compared with the installed dpkg version. Updating is the
  same download/install path; it removes only the app's temporary `.deb`.
- Icons: ArtCraft's site for the ArtCraft apps, the SolidCraft repository for SolidCraft.
- Verification: the download is checked against the release's `SHA256SUMS.txt` when present.
  The release also publishes detached `.asc` signatures; GPG verification is not done yet.

## ArtCraft OCI Flatpak remote

- The official ArtCraft remote (`getartcraft.com/artcraft-oci.flatpakrepo`) is signed and has
  arm64 builds.
- The store can install from it (`flatpak install --system -y artcraft-oci <id>`), and the
  OCI authenticator runs on a private session bus so it cannot hold a store job open.
- The current catalog uses the GitHub `.deb` builds instead: the 26.08 Flatpak runtime cannot
  access Android's `/dev/udmabuf`, and the document portal needs `/dev/fuse`, so Flatpak apps
  fail to launch on this device. The OCI support stays in the code for when the sandbox works.

## Metadata and other sources

- **Debian AppStream** (`appstream.debian.org`): catalog, descriptions, screenshots and icons.
- **Flathub AppStream** (`dl.flathub.org/repo/appstream`): the extra catalog of apps Debian lacks.
- **Flathub icons** (`dl.flathub.org/repo/appstream/aarch64/icons/...`): Flathub app icons.
- **GitHub API** (`api.github.com`): latest release tag and notes for the release apps.
- **ArtCraft website** (`getartcraft.com/images/apps/<slug>/icon.webp`): ArtCraft icons.
- **DroidNux components** (the desktop, Mesa and the GL extension) are installed separately by
  the app, not through the Apps store.

## Adding an app

- **Debian or Microsoft package:** add a `StoreApp` to `StoreCatalog.APPS` with its package name
  and category; updates use apt.
- **Flathub app:** add it to the Flathub catalog path; no extra install logic is needed.
- **GitHub release:** add an entry to `ReleaseCatalog.APPS` with its repository, package name,
  category, icon and source label. It needs an arm64 `.deb` asset named
  `<repo-name>-<version>-linux-aarch64.deb`.
