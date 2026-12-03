# Roadmap and open questions

Priorities for the hardware-acceleration branch. Keep the Chrome/libpci rendering fix separate
from video work until it is merged.

## P0 — measure before code

1. Confirmation of the session renderer and KWin: `droidnux-gpu-check`, KWin support information.
2. Chrome `chrome://gpu` and `chrome://media-internals` on AV1 and VP9 streams.
3. `vainfo` and `mpv` VP9/H.264 results.
4. Per-client `DroidNux.WL` copy path.
5. Frame pacing with `glmark2`/`vkcube` at a fixed 1920x1080 display.

The exact commands and fields are in [Measurement](measurement.md).

## P1 — functional gaps

- **H.264**: add `VAProfileH264High`/VLD and resolve SPS/PPS transport. `DNX_VIDEO_H264` exists,
  but `video_decoder.cpp:156-162` sets the MediaFormat once at open.
- **Flatpak VA/AHB**: scoped socket bind, VA driver in the extension, `LIBVA_*` in
  `GL_EXTENSION_VARIABLES`. Do not use `/tmp` wholesale. See [Flatpak](flatpak.md).
- **Firefox**: record the reason in `firefox-prefs.js`, then A/B measure before changing software
  decode.
- **Flatpak branches**: build more runtime branches or warn instead of silently using
  `LIBGL_ALWAYS_SOFTWARE=1`.
- **Chrome video**: force VP9 (cheap mitigation) or implement AV1/MediaCodec and SharedImage
  import (project). See [Video](video.md).

## P2 — later

HEVC; AV1/MediaCodec; GLES1; encoding and VA post-processing; 10-bit/4:2:2; explicit sync
(`linux-drm-syncobj-v1` versus the current acquire-fence/one-latch hold); vendor-WSI evaluation.

## Developer experience

The checker works in Konsole but is not convenient while an app is maximized on the monitor.
Feasibility is now verified; the design and evidence are in [Debug overlay](debug-overlay.md).
In short:

- A KWin script reads the active window (`pid`, caption, app id, fullscreen/maximized) and pushes
  JSON to a small Python/Gio service, which writes `/tmp/.droidnux-gpu-status`.
- The phone reads that file only while the debug toggle is on, and computes the per-process
  renderer verdict from `/proc` (Turnip/maps, render node, forced software, Chrome's GPU child and
  `--use-gl=disabled`), reusing the checker's logic.
- Session FPS/frame time, memory and battery come from `StatsSampler`; the app-reachable GPU proxy
  is the GPU process's CPU-time slope, labelled as a proxy. There is no in-app GPU percentage:
  Android 16 SELinux denies all KGSL sysfs reads, including the global counter, so the existing
  stats overlay GPU tile is not usable on this device. `adb shell dumpsys gpu` has per-UID work and
  per-PID memory but is shell/`DUMP`-gated, so the app needs Shizuku, root or an ADB sidecar for the
  session number. Per-app FPS, GPU time, decoder state and copy path are **not** available (KGSL has
  no per-client fdinfo/sysfs stats).
- Put it in the phone Touchpad tab or Home controls, not only in `DesktopActivity`'s quick menu.
  Read-only, off by default, about 1 Hz.

This is separate from the rendering fix and should be its own change once the P0 measurements are
done.

## Open questions

1. H.264 initialization data: protocol message or driver-side prepend?
2. Flatpak socket scope: per-socket bind, containing directory, or `/run` path; ownership and
   cleanup?
3. Firefox: permanent software decode or measured threshold to flip?
4. AV1: force VP9, or invest in AV1/MediaCodec and SharedImage import?
5. Which Flatpak runtime branches are in use, and which should be built?
6. What metric defines a win: `glmark2`, `vkcube`, drag FPS (74→107 in the KGSL boost comment),
   dropped frames, or power?

## Corrections to the earlier handoff

- Firefox's decode reason is in `DesktopEnvironment.kt:609-611`; the handoff said no reason was
  recorded. The cited `PLAN.md` is missing.
- `README.md` overclaimed H.264/HEVC/AV1 hardware decode and unconditional Flatpak GPU support;
  it now says VP9 hardware, other codecs CPU, and Flatpak GPU where the extension exists.
- The Chrome fix is DroidNux app-layer bind policy in `Burrow.kt`, not a Burrow C change. The
  submodule is clean at `305b759`.
- `chrome://gpu` *Video Decode: Hardware accelerated* is not per-stream proof; use
  `chrome://media-internals`.
