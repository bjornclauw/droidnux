---
title: Hardware acceleration support
summary: Index and measurement checklist for DroidNux hardware acceleration on `feature/gpu-acceleration`; details live in docs/hardware-acceleration/.
type: working-document
status: open
created: 2026-12-03
updated: 2026-12-03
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
  3.2 Mesa 26.2.5)` with hardware compositing/WebGL/WebGPU. YouTube AV1 still decodes on the CPU;
  see [Video](docs/hardware-acceleration/video.md).
- Firefox ESR renders WebRender on the GPU and keeps software video decode deliberately.
- No PR and no upstream push. Changes are local and on `origin/feature/gpu-acceleration` only.

## Documents

| Document | Contents |
|---|---|
| [Rendering](docs/hardware-acceleration/rendering.md) | The GPU gate, KWin/Plasma/Vulkan/Zink paths, AHardwareBuffer copies, Xwayland, fake DRM and GPU handicaps |
| [Video](docs/hardware-acceleration/video.md) | VP9-only VA-API, H.264 MediaCodec path, Firefox decode, AV1/VP9/YouTube and the SPS/PPS question |
| [Flatpak](docs/hardware-acceleration/flatpak.md) | GL extension branches, private `/tmp`, AHB/VA sockets, scoped exposure and security |
| [Chrome](docs/hardware-acceleration/chrome.md) | The libpci crash, the verified `chrome://gpu` result, browser checks, xdesx reference path and EGL config hazard |
| [Measurement](docs/hardware-acceleration/measurement.md) | Tools, commands, what to record, and the definition of a win |
| [Roadmap](docs/hardware-acceleration/roadmap.md) | P0/P1/P2, open questions, corrections and the proposed phone-screen debug overlay |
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
- Firefox video decode is software by a recorded CPU-cost decision, not a missing feature.

## Proposed phone-screen debug option

The user wants a debug option on the phone while a Linux app is maximized, showing whether that
app is on the GPU and some extra data. The design is recorded in
[Roadmap](docs/hardware-acceleration/roadmap.md#developer-experience): active KWin window/pid,
renderer and Turnip/render-node state, Chrome `--use-gl=disabled` and media decoder, FPS/frame
time, GPU busy/clock and the client copy path. It needs a small session-side status endpoint and a
phone Home/touchpad control; it is separate from the rendering fix.

## Working rule

All hardware-acceleration findings go into the documents above. If a page grows too large, split
it further rather than turning this index back into a dump. Keep the Chrome/libpci rendering fix,
the Flatpak VA work and the codec work as separate changes unless a measurement proves they
belong together.
