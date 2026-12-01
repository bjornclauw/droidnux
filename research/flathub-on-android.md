# Flathub on Android: blockers, precedents and plan

Checked 2026-12-01. Question: can Flathub apps be made to launch and work fully on
DroidNux, or is the Android sandbox a hard limit?

Status: **not started.** Current branch: `external-monitor` at `d08071b`.
Krita 5.3.5 from Flathub is installed on the test phone (OnePlus 15,
`CPH2747`); it fails before it starts. Debian’s Krita is 5.2.9.

## Answer

**For normal GUI apps, likely yes. For 100% Flatpak parity, no.**

Two Android limitations cause the present failures, and both can be worked
around in user space:

1. **No FUSE document store.** `xdg-document-portal` exports files through a
   FUSE mount, and an Android app cannot open `/dev/fuse`. A D-Bus service can
   implement `org.freedesktop.portal.Documents` and return the real paths the
   app already sees.
2. **No `/dev/udmabuf` access.** Flatpak binds `/dev/udmabuf` for
   `devices=dri`; the node exists on Android but SELinux denies the guest
   access, so `bwrap` fails with `cannot find /dev/udmabuf`. Most GUI apps never
   open it and only need `/dev/dri`.

DroidDeck and DroidNux’s own `origin/burrow` branch have already solved the
portal half. The remaining launch failure is the udmabuf bind.

What “fully” cannot mean without root: a real FUSE document store, a real
udmabuf device, and the Flatpak security boundary. DroidNux’s bwrap replacement
is explicitly not a security boundary; it ignores seccomp, read-only mounts and
namespaces.

## Measured state

Krita metadata:

```text
org.kde.krita 5.3.5 (Flathub)
runtime=org.freedesktop.Platform/aarch64/26.08
devices=dri
Exec=/usr/bin/flatpak run --command=krita --file-forwarding org.kde.krita @@ %F @@
```

Running it in the guest:

```text
bwrap: cannot find /dev/udmabuf
```

The guest’s `/dev/fuse` and `/dev/udmabuf` both return permission denied.

## Primary sources

### DroidNux own branch: `origin/burrow`

Commit **`d857eb2`** (“Flatpak apps get files from the portals”) is the
ready-made upstream fix and is **not** in our branch:

```text
git show d857eb2
git show origin/burrow:container/src/main/assets/desktop/droidnux-documents
git show origin/burrow:container/src/main/assets/desktop/droidnux-bwrap
```

It adds:

- **`droidnux-documents`**: `org.freedesktop.portal.Documents` without FUSE.
  Every path gets an empty document id, so portals hand over the path the app
  already sees. `GetMountPoint` returns NotSupported, so Flatpak binds no
  `/run/flatpak/doc`.
- **`.flatpak-info`** written into the new bwrap root instead of bind-mounted,
  so the portals can read it through `/proc/<pid>/root`.
- **Burrow**: `/proc/<pid>/root` is a chrooted process’s own root (submodule
  commit `f16923a`); recursive bind mounts and readable `/sys` directories for
  Flatpak’s GPU.
- **File access**: `flatpak override --user --filesystem=home
  --filesystem=/sdcard --filesystem=/mnt/media_rw`.
- **Portals get a KDE backend**: `XDG_CURRENT_DESKTOP=KDE` is set before D-Bus;
  wallet/KWin ordering fixed; `wayland-0` exported to the activation
  environment.

Our branch’s Burrow submodule is `1d07c04`; `d857eb2` uses `f16923a`. Both are
descendants of our `1d07c04`, so the submodule update is a fast-forward.
`origin/burrow`’s tip uses `305b759`.

`origin/burrow` is 76 commits ahead and 26 behind `external-monitor`; the
merge base is `f8ddc1f`. A full merge is not trivial. The portal fix may need
more of the branch than one commit.

### DroidDeck

The strongest external precedent; it runs Flathub on Android with a custom
bwrap:

- Docs: <https://github.com/Droid-Deck/DroidDeck/blob/main/docs/development/flatpak.md>
- Portal fix: <https://github.com/Droid-Deck/DroidDeck/pull/3190>
  (“xdg-document-portal needs a FUSE mount, and that isn’t available on
  Android”).
- udmabuf confirmation: <https://github.com/Droid-Deck/DroidDeck/pull/3266>
  (“its software render device needs `/dev/udmabuf`, which an Android app can’t
  open”).
- `FLATPAK_BWRAP`/`BwrapSpawner`:
  <https://github.com/Droid-Deck/DroidDeck/blob/main/tools/linuxfs/overlay/usr/local/bin/droiddeck-bwrap>
  and
  <https://github.com/Droid-Deck/DroidDeck/blob/main/app/src/main/java/com/droiddeck/launcher/runtime/BwrapSpawner.kt>
- `droiddeck-documents` is effectively the same service as
  `droidnux-documents`.

DroidDeck’s bwrap is a **tree builder**: it skips a bind whose source is
missing instead of failing the launch. DroidNux’s `droidnux-bwrap` performs a
real `libc.mount`, and its `os.path.exists(source)` check fails on
`/dev/udmabuf` because the guest user cannot stat it. That is the remaining
difference.

### Flatpak upstream

- **PR #6158** (merged March 2025) added `/dev/udmabuf` to `--device=dri`. It
  binds the path whenever it exists, without checking that the sandbox user can
  open it.
  <https://github.com/flatpak/flatpak/pull/6158>
- There is no Flatpak option or environment variable to skip the bind.

### xdesx

`n2ray/xdesx` is a Burrow/Ubuntu/X11 desktop, but it has **no Flatpak, bwrap or
document-portal code**. It installs `xdg-desktop-portal` and tests the file
chooser for ordinary host apps. Nothing to reuse for Flatpak. No separate
`xdex` repository was found; the local source is `xdesx`.

## Plan

### Phase 0: branch and baseline

Create `flathub-poc` from `external-monitor`. Keep the Store and
external-monitor work untouched. Record the current Krita `flatpak run` output.

### Phase 1: take the upstream portal fix

Preferred: merge or rebase `origin/burrow` into a dedicated branch, because the
portal fix depends on Burrow and bwrap changes beyond one commit. Resolve
conflicts with our Store/external-monitor work.

Minimal alternative: cherry-pick `d857eb2` and update the Burrow submodule to
`f16923a` (or the latest compatible `origin/burrow` submodule), then port the
bwrap `.flatpak-info` change from the upstream asset. Expect conflicts because
our `DesktopEnvironment.kt` still has inline scripts while upstream moved them
to assets in `fa382ef`.

Success check: a Flatpak app can open a file through the KDE chooser and the
portal reports a real path.

### Phase 2: fix the udmabuf bind

Patch `droidnux-bwrap` so an inaccessible device bind does not abort the
launch. Options:

- **Skip**: if `source == "/dev/udmabuf"` and stat fails, log and continue.
  The sandbox still has `/dev` and `/dev/dri`; apps that need udmabuf fail
  later.
- **Placeholder**: bind an empty regular file at `/dev/udmabuf`; apps that only
  stat it see a path, apps that open it get an error.
- **Minimal guest `/dev`** without udmabuf (Selkie issue #173’s direction) is
  cleaner long-term but more invasive.

Do not try to make the real device accessible; Android SELinux blocks it. Test
Krita to confirm the bind was the only launch blocker.

### Phase 3: test matrix

- Krita: launch, GPU/GL, open/save, file chooser, drag/drop.
- GTK app (Inkscape), Electron app (Telegram/VS Code; Electron sandbox is
  already disabled), Wayland and X11 apps.
- Audio and input.
- `/sdcard` and USB access through portals.
- `flatpak update` from the Apps store.

### Phase 4: product decisions

- Mark or hide Flathub apps that require a real FUSE document store or
  udmabuf.
- Keep Debian/vendor `.deb` alternatives preferred where they exist.
- Document that the custom bwrap is not a security sandbox.
- Upstream the udmabuf patch to `origin/burrow` instead of maintaining a fork.

### Phase 5: merge strategy

- Rebase our 26 commits onto `origin/burrow`, or merge `origin/burrow` into a
  long-lived branch and resolve the Store/external-monitor conflicts.
- The targeted cherry-pick is for the proof of concept; the long-term base
  should follow upstream `burrow`.

## Effort and risks

- Proof of concept (portal fix + udmabuf skip + Krita): about one to two days.
- Solid Flathub support across apps: days to a couple of weeks, mostly testing
  GPU/portal edge cases.
- Risks: merge conflicts with our Store work; the custom bwrap is not a
  security boundary; some apps will still fail on real FUSE/udmabuf; the
  Burrow submodule update affects the whole desktop.

## Open decisions

1. **Merge strategy**: rebase onto `origin/burrow` vs targeted cherry-pick for
   the proof of concept.
2. **udmabuf handling**: skip the bind or bind a placeholder.
3. **Product posture**: offer Flathub as a best-effort source with a caveat, or
   only expose apps that pass the test matrix.
4. **Security**: state clearly that Flatpak’s sandbox is not enforced on
   Android.

## References

- DroidNux `origin/burrow` commit:
  <https://github.com/RickyTr99/droidnux/commit/d857eb2>
- Burrow submodule: <https://github.com/RickyTr99/burrow>
- DroidDeck Flatpak docs, PRs #3190 and #3266 (links above)
- Flatpak PR #6158: <https://github.com/flatpak/flatpak/pull/6158>
- Selkie `/dev` issue: <https://github.com/droidc-dev/Selkie/issues/173>
- Selkie portal `/proc` issue: <https://github.com/droidc-dev/Selkie/issues/176>
- xdesx: <https://github.com/n2ray/xdesx>
