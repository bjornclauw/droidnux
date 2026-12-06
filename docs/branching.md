# Branches, remotes and upstream work

This repository is a fork of `RickyTr99/droidnux`. The original project is the
source of the Linux desktop, the Store and the Burrow runtime; our fork adds
features and experiments.

## Remotes

| Remote | Repository | Use |
| --- | --- | --- |
| `origin` | `bjornclauw/droidnux` | our fork; push our branches here |
| `upstream` | `RickyTr99/droidnux` | the original; read-only |

Keep the names this way. `origin` is always ours; `upstream` is always the
original. Do not add a third remote with a similar name.

## Branches

| Branch | Meaning |
| --- | --- |
| `main` | mirror of `upstream/main`; no direct commits |
| `upstream-mirror` | local, read-only mirror of `upstream/burrow`; never pushed |
| `external-monitor` | our long-lived feature branch |
| `feature/<topic>` | new feature branches of ours |
| `sync/upstream-YYYY-MM-DD` | temporary branch for a larger upstream merge |

Our work lives in feature branches. `main` stays equal to `upstream/main`, so
`git log main..upstream/main` should normally be empty. `upstream-mirror` is the
reference for the original project’s active `burrow` branch; it is not our work
and is never committed to.

`external-monitor` is our branch even though it does not have the `feature/`
prefix. New branches use `feature/<topic>`.

## Burrow

“Burrow” names three different things:

1. **The Burrow runtime** — the submodule `container/src/main/cpp/burrow`, from
   `RickyTr99/burrow`. Follow upstream and pin a commit.
2. **DroidNux’s `burrow` branch** — the original project’s development branch,
   tracked locally as `upstream-mirror`.
3. **Our branches** — never name one `burrow`; use `feature/<topic>`.

If Burrow itself needs a local patch, use a separate branch/fork of Burrow and
document it here. Do not silently change the submodule commit.

## Syncing

### Keep `main` equal to upstream main

```powershell
git fetch upstream
git switch main
git merge --ff-only upstream/main
git push origin main
```

If the fast-forward fails, stop: `main` has local commits and should not. Move
them to a feature branch first.

### Refresh the upstream Burrow reference

```powershell
git fetch upstream
git switch upstream-mirror
git merge --ff-only upstream/burrow
```

`upstream-mirror` is local only. Do not push it.

### Bring upstream work into a feature

```powershell
git switch feature/my-work
git merge upstream-mirror
# or cherry-pick the specific commits
```

For a large merge, use a sync branch so the feature branch stays reviewable:

```powershell
git switch -c sync/upstream-2026-12 feature/my-work
git merge upstream-mirror
# resolve, build, test
git switch feature/my-work
git merge --ff-only sync/upstream-2026-12
git branch -d sync/upstream-2026-12
```

## Ownership while merging upstream

| Area | Rule |
| --- | --- |
| `container/src/main/cpp/burrow` | upstream; take the upstream commit |
| `DesktopEnvironment.kt`, `container/src/main/assets/desktop/*` | upstream; reapply only our small changes |
| `display/src/main/cpp/*` | merge; our external-monitor work is authoritative |
| `app/.../desktop/*` | merge; our external display/touchpad work is authoritative |
| `AppStore.kt`, `StoreScreen.kt`, `StoreCatalog.kt`, `AppViewModel.kt` | ours; port upstream Store features deliberately |
| `README.md`, `docs/*`, `research/*` | merge both |

The Store is the main exception to “follow upstream”. Upstream has its own
Store/backports/install work; ours has ArtCraft, SolidCraft, per-app updates,
search and details. Keep our Store and port the upstream features we want
(backports, vendor repositories, background installs, reinstall robustness)
rather than accepting upstream’s Store wholesale.

See `docs/store-sources.md` for package sources and
`research/flathub-on-android.md` for the Flatpak/Flathub plan.

## Naming rules

- Our feature branches: `feature/<topic>` (or `external-monitor` for the
  existing one).
- Temporary upstream merges: `sync/upstream-YYYY-MM-DD`; delete after merging.
- App releases: `app-v<major>.<minor>.<patch>`; CI builds that version.
- Component releases: tags on the feature/product branch that is being released;
  do not tag `main` unless it contains the release.
- Never push `upstream-mirror`.

## Current state

- `main` = `upstream/main` at `2883867`.
- `external-monitor` = our long-lived feature branch; this document lives there.
- `upstream-mirror` = `upstream/burrow` at `f66d970`.
- `feature/burrow-upgrade` = the first upstream merge, from `external-monitor`
  onto `upstream-mirror` (`f66d970`). It builds, passes `:container:testDebugUnitTest`,
  `:app:assembleDebug` and `:app:lintDebug`.
- Our fork (`origin`) has `main`, `external-monitor` and
  `feature/burrow-upgrade`; upstream-only branches were removed from the fork.
  They remain on `upstream` for reference.

### What the first merge took

From upstream: cameras, the no-FUSE document portal and Flatpak file access,
systemd-less services (`logind`, `systemctl`, `journalctl`, timers), orientation,
network and Bluetooth in Plasma, pointer settings, AppImages, `InstallService`,
the session-killed notice, and the newer Burrow runtime.

Kept ours: the external-monitor display/presenter work, the phone UI, and the
Store (ArtCraft/SolidCraft, per-app updates, sources, search, details).

Deferred: upstream’s Store backports/vendor repositories and its updates page.
`BackportsCatalog.kt` and `VendorRepository.kt` are present but not wired into
our Store yet; port them deliberately on a `feature/store-*` branch.

