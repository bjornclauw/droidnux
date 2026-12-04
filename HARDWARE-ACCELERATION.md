---
title: Hardware acceleration support
summary: Index and measurement checklist for DroidNux hardware acceleration on `feature/gpu-acceleration`; details live in docs/hardware-acceleration/.
type: working-document
status: open
created: 2026-12-03
updated: 2026-12-04
---

# Hardware acceleration support

This is the index and measurement checklist for the `feature/gpu-acceleration` branch. The
detailed notes live in [`docs/hardware-acceleration/`](docs/hardware-acceleration/README.md);
keep this page short enough to use as a checklist.

## Current state

- Branch `feature/gpu-acceleration`, based on `external-monitor` (`406cdd5`), pushed to
  `origin/feature/gpu-acceleration`.
- `2cb3efc` adds `droidnux-gpu-check`, its documentation, and the Chrome/libpci fix in DroidNux's
  `Burrow.kt`. `cd9ac2a` started this working document; `6a97f7f` added the repository and online
  findings; `bf8ff0d` preserved the local research and work notes.
- The libpci fix is app-layer policy, not a Burrow C change: when Android hides
  `/sys/bus/pci/devices`, Burrow binds an empty folder over it so Chromium's GPU process does not
  exit. The Burrow submodule is clean.
- Chrome 158 Flatpak was verified on the OnePlus (Adreno 840): GPU process crash count 0;
  `chrome://gpu` reports `ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES
  3.2 Mesa 26.3.1)` with hardware compositing/WebGL/WebGPU. YouTube AV1 still decodes on the CPU;
  see [Video](docs/hardware-acceleration/video.md).
- Firefox ESR renders WebRender on the GPU and keeps software video decode deliberately.
- Mesa is `26.3.1-dn1`: the 26.2.6 MSRTSS transients (`0010`/`0011`) and the KGSL timestamp poll
  (`0006`) are upstream in 26.3.1 and their patches are dropped; the other eight WSI/Turnip/Zink
  patches are kept. `build.sh` builds wayland-protocols 1.49 because Debian trixie and the
  Freedesktop SDKs are older. The Chrome-only MSRTSS override was removed after the 26.3.1 test.
  `Component.kt` points Mesa at the fork release `mesa-26.3.1-dn1`; Plasma still uses upstream.
  The fix is on `origin/feature/gpu-acceleration` (`26918e5`).
- Firefox ESR renders on the GPU (WebRender/Zink) but decodes video on the CPU by default. A
  test-only `droidnux-firefox-vaapi` profile enables VP9 VA-API; AV1 is scoped in
  [Video](docs/hardware-acceleration/video.md). Measurements: VA-API decodes at ~0.37 ms/frame,
  but YouTube dropped ~24% at both 720p60 and 1440p60 (~45 fps), and the normal software profile
  dropped the same at 1440p. `DMABUF_SURFACE_EXPORT` is statically blocked for Mesa in ESR; rolling
  the session Mesa back to 26.2.5-dn10 did not change the drop. Suspect the external-display
  presenter/KWin pacing, not VA-API. The test is paused. No PR and no upstream push; the Mesa work
  is on `origin/feature/gpu-acceleration`, the Firefox test on `feature/firefox-vaapi`.
- Device state after the A/B: session Mesa is rolled back to `26.2.5-dn10` (`/opt/droidnux/mesa`;
  26.3.1 kept at `/opt/droidnux/.mesa-2631`), while the Flatpak GL extension stays `26.3.1`.
  `Component.kt` still points at `26.3.1-dn1`; do not tap the GPU update until the rollback is
  reverted.

## Todo

1. [x] **Fix the Chrome WebGL glitch.** ANGLE's 4×AA canvas hit Zink's emulated
   `GL_EXT_multisampled_render_to_texture`. Mesa 26.2.6's transient-validity backport was not
   enough on KGSL; Mesa 26.3.0's `zink: emulated multisampled render to texture breaks the next
   draw` fixed the remaining race, and 26.3.1 includes it. Tested with the Chrome extension at
   `26.3.1-dn1` and `DROIDNUX_CHROME_MSRTSS=0`: 4× MSAA, 52–54 FPS, no snow for several minutes,
   two benchmark windows clean, `chrome://gpu` hardware accelerated. The override and test switch
   are removed from `droidnux-bwrap`; no Chrome flags are used.
   - [x] Publish the `mesa-26.3.1-dn1` release on `bjornclauw/droidnux`; `Component.kt` uses it
     for Mesa only. The app APK must contain the new component metadata (it is hardcoded today), so
     updating an old APK's component list still shows the older Mesa; install the rebuilt APK first.
2. [ ] **Firefox VA-API VP9 / AV1** — paused after measurement.
   - [x] Add the `droidnux-firefox-vaapi` test profile: separate profile, VA-API VP9 prefs on,
     AV1 off, `MOZ_LOG=FFmpegVideo:5`. The normal Firefox profile stays software.
   - [x] Measured: VA-API decodes at ~0.37 ms/frame, but YouTube dropped ~24% at both 720p60 and
     1440p60 (~45 fps), and the normal software profile dropped the same at 1440p.
     `DMABUF_SURFACE_EXPORT` is statically blocked for Mesa in ESR; rolling the session Mesa back
     to 26.2.5-dn10 did not change it. Not a decode/VA-API problem.
   - [ ] Find and fix the external-display presenter/KWin 45 fps pacing (the normal software
     profile has it too). See [Video](docs/hardware-acceleration/video.md).
   - [ ] Scope AV1 (new protocol/profile/bitstream path) in [Video](docs/hardware-acceleration/video.md);
     start it only after the present path is fixed.
3. [ ] **Phone-side foreground-app debug overlay** — design and evidence in
   [Debug overlay](docs/hardware-acceleration/debug-overlay.md).
   - [ ] Add the guest status endpoint: a KWin script plus `droidnux-statusd` writes
     `/tmp/.droidnux-gpu-status` with PID, caption, app id, fullscreen/maximized, geometry and a
     timestamp.
   - [ ] Read it from the phone only while an external desktop is active and the debug toggle is
     on: about 1 Hz, staleness badge, off by default.
   - [ ] Show the active window, the renderer verdict (Turnip/render node/software, Chrome GPU
     child, `--use-gl=disabled`), the GPU-process CPU-time proxy and session FPS/frame time.
   - [ ] Do not show a per-app GPU percentage; it does not exist on KGSL. Decide the optional
     session GPU source (ADB sidecar, Shizuku or none) and add a **Linux desktop GPU (session)**
     row only when that source supplies the per-UID `dumpsys gpu --gpuwork` value.
   - [ ] Fix or hide the desktop stats overlay GPU tile, which is not usable on Android 16 because
     SELinux denies KGSL sysfs to the app.
   - [ ] Build, test, update the docs, commit and push to `origin/feature/gpu-acceleration`.

## Watch

- [x] Re-tested Mesa **26.3.1** with `DROIDNUX_CHROME_MSRTSS=0`; its release notes list
  `zink: emulated multisampled render to texture breaks the next draw`. The page stayed clean
  without a pixel readback for several minutes at 4× MSAA and 52–54 FPS, including two benchmark
  windows, so the Chrome override and its test switch were removed. See
  [Chrome](docs/hardware-acceleration/chrome.md).

## Component update flow

- `Component.kt` metadata is compiled into the APK today. An APK built before the 26.3.1 bump only
  knows the older Mesa, so its Components screen reinstalls that one; install the rebuilt APK first.
- Updating Mesa replaces `/opt/droidnux/mesa`; it does not update the Flatpak GL extension in a
  running session. `droidnux-flatpak-gl` installs that extension at the next session start, so
  restart the desktop.
- Fully quit Chrome after the extension update. A new window in an already-running Chrome keeps
  the old extension loaded and will still show the old bug.
- Plasma still uses the upstream release base; only Mesa points at the fork release for now.

## Documents

| Document | Contents |
|---|---|
| [Rendering](docs/hardware-acceleration/rendering.md) | The GPU gate, KWin/Plasma/Vulkan/Zink paths, AHardwareBuffer copies, Xwayland, fake DRM and GPU handicaps |
| [Video](docs/hardware-acceleration/video.md) | VP9-only VA-API, H.264 MediaCodec path, Firefox decode, AV1/VP9/YouTube and the SPS/PPS question |
| [Flatpak](docs/hardware-acceleration/flatpak.md) | GL extension branches, private `/tmp`, AHB/VA sockets, scoped exposure and security |
| [Chrome](docs/hardware-acceleration/chrome.md) | The libpci crash, the verified `chrome://gpu` result, browser checks, xdesx reference path and EGL config hazard |
| [Debug overlay](docs/hardware-acceleration/debug-overlay.md) | Verified KWin active-window/PID path, what per-app data exists, the v1 design and its limits |
| [Measurement](docs/hardware-acceleration/measurement.md) | Tools, commands, what to record, and the definition of a win |
| [Roadmap](docs/hardware-acceleration/roadmap.md) | P0/P1/P2, open questions, corrections and the debug-overlay next step |
| [Research](docs/hardware-acceleration/research.md) | DroidDeck, xdesx, Termux:VA, Chromium/Flatpak findings and sources |

## Measurement checklist

Run these before changing drivers, VA-API or compositor code. Details and expected results are in
[Measurement](docs/hardware-acceleration/measurement.md).

- [ ] Session gate: `droidnux-gpu-check`, `qdbus6 org.kde.KWin /KWin supportInformation`, `/dev/kgsl-3d0`, `/dev/dri`.
- [ ] Chrome page: `chrome://gpu` — graphics features, `GL_RENDERER`, GPU crash count, Ozone platform.
- [ ] Chrome stream: YouTube AV1 and VP9 → `chrome://media-internals` `kVideoDecoderName`, dropped frames, CPU.
- [ ] Video: `vainfo`; `mpv --hwdec=vaapi --msg-level=vd=v` on VP9 and H.264.
- [ ] Flatpak: `DROIDNUX_AHB_SOCKET`, `/dev/kgsl-3d0`, VA socket and GL extension visible inside the sandbox.
- [ ] Copies: `adb logcat -s DroidNux.WL` — `app buffer, no copies` vs `copied by the CPU` per client.
- [ ] Pacing: `glmark2`/`vkcube` at a fixed 1920x1080 display plus the stats overlay, before claiming a performance win.

## Known gaps

- Chrome rendering is hardware; **video** is not. Flatpak has no VA driver and the driver only
  advertises VP9, while YouTube serves AV1. See [Video](docs/hardware-acceleration/video.md) and
  [Flatpak](docs/hardware-acceleration/flatpak.md).
- H.264/HEVC/AV1 decode, encoding and VA post-processing are not implemented.
- Flatpak GL only covers the runtime branches listed in `Component.kt`; other branches silently
  fall back to software.
- Firefox video decode is software by a recorded CPU-cost decision, not a missing feature; the
  `droidnux-firefox-vaapi` test overlay enables VP9 VA-API for measurement only.
- The desktop stats overlay's GPU tile reads KGSL `gpu_busy_percentage`, which Android 16 SELinux
  denies to the app (and to adb shell: no `untrusted_app` allow in the vendor policy). The tile is
  therefore not a usable source on the OnePlus; it needs hiding, relabelling or replacing with the
  GPU-process CPU proxy.

## Phone-screen debug option

A debug option on the phone while a Linux app is maximized is **feasible in a reduced form**.
Verified on the device: a KWin script can read the active window's `pid`, caption, app id and
fullscreen/maximized state and push it to a small Python/Gio service, which writes a JSON status
file. The phone can then inspect that process family in `/proc` for Turnip/render-node/software
state and combine it with session-global frame timing. GPU load is different: Android 16 SELinux
denies the app every KGSL sysfs read, including the global busy counter, so there is no in-app GPU
percentage at all. Android's per-UID eBPF GPU work would give the desktop's GPU total (all guest
apps share one UID), but `dumpsys gpu` is shell/`DUMP`-gated; it needs Shizuku, root or an ADB
sidecar. The best app-reachable proxy is the GPU process's CPU-time slope, labelled as a proxy.

Not available: per-app FPS, GPU time, dropped frames, decoder name and copy path. A browser's
`chrome://gpu`/`media-internals` cannot be read from outside without launch flags. See
[Debug overlay](docs/hardware-acceleration/debug-overlay.md) for the evidence and v1 design.

## Working rule

All hardware-acceleration findings go into the documents above. If a page grows too large, split
it further rather than turning this index back into a dump. Keep the Chrome/libpci rendering fix,
the Flatpak VA work and the codec work as separate changes unless a measurement proves they
belong together.
