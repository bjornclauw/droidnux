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
A phone-screen debug option should show the active Linux window and its actual path, not just
the session-wide renderer:

- active KWin window: desktop id, caption, pid;
- renderer and GPU path for that pid: Turnip/Zink, render node, software fallback;
- Chrome `--use-gl=disabled` and `chrome://media-internals` decoder name when it is a browser;
- FPS/frame time from the presenter, dropped frames, GPU busy/clock and memory;
- a “copy” line for the client's buffer path where it can be attributed.

Design constraints:

- The phone UI runs in the app process; the active window and `/proc` live in the guest session.
  It needs a small **session status endpoint** (a file or socket written by a guest helper and
  read by the app), not a new Burrow for every refresh.
- The helper must run as the desktop user inside the session to see the same processes and
  environment; startup and lifetime belong in `droidnux-session`.
- The overlay should be read-only and disabled by default. It must not run on every frame.
- KWin gives the active window and pid; `droidnux-gpu-check` already knows how to inspect a pid.
- A phone UI is only useful if it is reachable when the desktop is on the monitor, so it belongs
  in the phone Home/touchpad controls, not only in `DesktopActivity`'s quick menu.

This is separate from the rendering fix and should be its own change once the doc split and P0
measurements are done.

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
