# Where the Apps store gets its packages

Every item in the Apps store resolves to one of the sources below. The source decides how the
package is installed, how updates are found, and where its metadata and icon come from.

| Source | Used for | Install | Updates |
| --- | --- | --- | --- |
| Debian archive (`deb.debian.org`) | Most store apps and tools | `apt-get install` | `apt-get install --only-upgrade <packages>` |
| Debian backports (`trixie-backports`) | Newer releases built for stable | `apt-get install -t trixie-backports` | per-package apt |
| Vendor apt repositories | Visual Studio Code, Firefox, Brave, Sublime Text/Merge, Element, GitHub CLI | `apt-get install` after adding the vendor's repository | per-package apt |
| Flathub (`dl.flathub.org`) | Flatpak apps | `flatpak install --system flathub <id>` | `flatpak update --system <id>` |
| GitHub releases (`github.com/storytold/*`) | The 17 ArtCraft apps | Download `<app>-<version>-linux-aarch64.deb`, then `apt-get install ./file.deb` | Check `/releases/latest`, download the newer arm64 `.deb`, install it |
| GitHub releases (`github.com/bherbruck/solidcraft`) | SolidCraft | Same as ArtCraft | Same as ArtCraft |
| GitHub releases (`github.com/...`) | Curated GitHub apps (Vesktop, Bruno, Beekeeper Studio, Feishin, YouTube Music, Pulsar, LocalSend, draw.io, SiYuan, Mattermost, Tabby, Motrix, RustDesk, Ferdium, GitHub Desktop) | Download the arm64 `.deb` from the latest release, then `apt-get install ./file.deb` | Compare the latest release tag with the installed package |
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

## Debian backports

- Catalog: Debian's `trixie-backports` package list, cached for a week in `store/backports.tsv`.
- The store adds the backports source when installing a package from it (`AppStore.BACKPORTS`).
- The app page offers stable and backports side by side, and starts on the installed one.
- Versions come from the backports index; updates are per installed package, through apt.
- Backports packages keep the `backports:` prefix in store keys; apt receives the plain package name.

## Vendor apt repositories

- This covers Visual Studio Code (Microsoft), Firefox (Mozilla), Brave, Sublime Text and Sublime
  Merge, Element (Matrix) and the GitHub CLI.
- The store adds each vendor's key and apt source on the first install of one of its packages
  (`VendorRepository`), then uses apt.
- Updates use the same per-package apt path.
- Icons: the store's Flathub icon fallback when no Debian icon is available.

## Flathub

- Install: `flatpak remote-add --system --if-not-exists flathub …`, then
  `flatpak install --system -y flathub <id>`.
- Updates: `flatpak update --system -y <id>`.
- The store adds DroidNux's GL extension for the app's runtime after install.
- Catalog and screenshots: Flathub's AppStream metadata.
- Icons: `dl.flathub.org/repo/appstream/aarch64/icons/128x128/<id>.png`.
- Verification: Flatpak's signed OSTree metadata and commits.
- Android status: `droidnux-bwrap` skips `/dev/udmabuf`, which Android does not expose, so Flatpak
  apps such as Krita can start. The document portal still has no FUSE; DroidNux uses
  `droidnux-documents` instead. See [Flathub on Android](../research/flathub-on-android.md).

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

## Curated GitHub applications

- The store also lists apps whose vendors publish an arm64 `.deb` on GitHub and have no apt
  repository: Vesktop, Bruno, Beekeeper Studio, Feishin, YouTube Music, Pulsar, LocalSend,
  draw.io, SiYuan, Mattermost, Tabby, Motrix, RustDesk, Ferdium and GitHub Desktop.
- `AppStore.GITHUB` maps each package to its repository. The first install downloads the arm64
  `.deb` from the latest release and installs it with apt.
- Updates compare the latest release tag with the installed dpkg version.
- Icons come from the vendor's release or Flathub when it has the app.

## ArtCraft OCI Flatpak remote

- The official ArtCraft remote (`getartcraft.com/artcraft-oci.flatpakrepo`) is signed and has
  arm64 builds.
- The store can install from it (`flatpak install --system -y artcraft-oci <id>`), and the
  OCI authenticator runs on a private session bus so it cannot hold a store job open.
- The current catalog uses the GitHub `.deb` builds instead, which do not need a Flatpak runtime.
  Flatpak launch is now possible because `droidnux-bwrap` skips Android's missing
  `/dev/udmabuf`; the OCI support stays available for Flatpak builds.

## Metadata and other sources

- **Debian AppStream** (`appstream.debian.org`): catalog, descriptions, screenshots and icons.
- **Flathub AppStream** (`dl.flathub.org/repo/appstream`): the extra catalog of apps Debian lacks.
- **Flathub icons** (`dl.flathub.org/repo/appstream/aarch64/icons/...`): Flathub app icons.
- **GitHub API** (`api.github.com`): latest release tag and notes for the release apps.
- **ArtCraft website** (`getartcraft.com/images/apps/<slug>/icon.webp`): ArtCraft icons.
- **DroidNux components** (the desktop, Mesa and the GL extension) are installed separately by
  the app, not through the Apps store.

## Adding an app

- **Debian package:** add a `StoreApp` to `StoreCatalog.APPS` with its package name and category;
  updates use apt.
- **Vendor package:** add the package to `VendorRepository.BY_PACKAGE` and a `StoreApp` with the
  vendor label; the first install sets up the vendor's apt source.
- **Flathub app:** add it to the Flathub catalog path or give the `StoreApp` a `flathub` id; no
  extra install logic is needed.
- **GitHub release:** add an entry to `ReleaseCatalog.APPS` for ArtCraft/SolidCraft, or to
  `AppStore.GITHUB` for a curated GitHub app. It needs an arm64 `.deb` in the release.
