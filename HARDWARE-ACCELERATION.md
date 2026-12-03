---
title: Hardware acceleration support
summary: Working document for DroidNux hardware acceleration on `feature/gpu-acceleration`: what renders on the Adreno, what stays on the CPU, the Chrome/libpci fix, and the Flatpak VA-API and codec work still to do.
type: working-document
status: open
created: 2026-12-03
updated: 2026-12-03
---

# Hardware acceleration support

This is the working document for the `feature/gpu-acceleration` branch, intended to become the main branch for DroidNux hardware acceleration support. It starts from the 2026-12-03 handoff, adds the verified Chrome fix, and will collect the repository and online investigations for the remaining work.

The original survey answered: "inside the Linux environment, what will be hardware rendered, are there still gaps". The findings below are read from the code unless marked as measured.

## What the user wants

- A clear picture of what the guest (Debian + Plasma) renders on the device's GPU today, and which parts still fall back to software.
- Future work to close the gaps that matter, cheapest first.

## The one gate

`container/src/main/assets/desktop/droidnux-session:175` decides everything:

```sh
if [ -f "$MESA/droidnux-mesa.version" ] && [ -e /dev/kgsl-3d0 ]; then
```

Hardware rendering means **Adreno via KGSL plus the DroidNux Mesa component installed**. Otherwise line 197 prints `GPU: software rendering` and sets `LIBGL_DRI3_DISABLE=1` (needed to dodge a Mesa 25.0 `zink_destroy_screen` deadlock that would hang X11 apps on Xwayland, lines 198-202). There is no partial path: Turnip is freedreno-only and Zink needs Vulkan, so Mali/PowerVR get llvmpipe for KWin, Plasma, every GL app and WebRender. `README.md:48` states this as a requirement rather than a bug to fix.

## Hardware today (Adreno + Mesa component)

| Path | Evidence |
| --- | --- |
| KWin compositing | EGL/GBM into AHardwareBuffers the app allocates, Mesa patch 0004; presented to SurfaceFlinger with no copy. `display/src/main/cpp/core/allocator.h:1-13` |
| Guest Vulkan | Turnip on KGSL, swapchain images from the app's allocator, Mesa patch 0003 |
| Guest OpenGL (GLX and EGL) | Zink on Turnip: `MESA_LOADER_DRIVER_OVERRIDE=zink`, `__GLX_VENDOR_LIBRARY_NAME=droidnux` (`droidnux-session:181-183`) |
| Firefox WebRender and WebGL | On Zink; the Samsung UBWC-hint comment at `droidnux-session:184-186` exists because WebRender runs on the GPU |
| Flatpak apps | Same Mesa as the GL extension `org.freedesktop.Platform.GL.droidnux` (`guest/mesa/flatpak.sh`) |
| Video decode | VA-API → the app's MediaCodec server, frames exported as NV12 dma-buf and sampled by the GPU (`guest/va/droidnux_drv_video.c`, `display/src/main/cpp/core/video_decoder.cpp`) |
| Cursor and presentation | Separate `ASurfaceControl` hardware layers; the Android side never renders, only presents (`display/src/main/cpp/core/presenter.h:1-10`) |

## The gaps, in the order I would take them

### 1. H.264, HEVC and AV1 decode: software (biggest win)

The VA driver advertises exactly one profile — `static const VAProfile profiles[] = {VAProfileVP9Profile0}` (`guest/va/droidnux_drv_video.c:441`) — and `VAEntrypointVLD` only (lines 457-463). `context->codec = profile == VAProfileVP9Profile0 ? DNX_VIDEO_VP9 : 0` (line 745). So mpv and ffmpeg decode H.264/HEVC/AV1 on the CPU.

**The app side already exists and is unused:** `display/src/main/cpp/core/video_protocol.h:28-31` defines `DNX_VIDEO_H264 = 2`, and `video_decoder.cpp:84-87` maps it to `video/avc` and creates that decoder. Only the guest driver never sends that codec. So the work is mostly guest-side:

- Accept `VAProfileH264High` (and later `VAProfileHEVCMain`) in `profiles[]` / `supported()`.
- Parse the H.264 params mpv sends (`VACodecBeginBufferH264`, `VACodecSliceBufferH264`, `VABufTypeCodedVideoData`) into a byte stream, rather than the manual bit reading the VP9 path does (`vp9_end_picture`, lines 400-437, and the frame-header bit reader above it).
- **The real design question:** MediaCodec's H.264 decoder wants SPS/PPS as `csd-0`/`csd-1` in its format, while VA-API delivers them as separate `VABufTypeCodecSpecificData` buffers and expects them prepended to the first frame. `video_decoder.cpp:156-162` sets the format once at `DNX_VIDEO_OPEN`, so the protocol needs a way to pass initialization data, or the driver must cache the first SPS/PPS and prepend it. Decide this before writing code; it is where the VP9 design does not carry over.
- HEVC needs the same treatment plus its own VLD params. AV1 needs `DNX_VIDEO_AV1` and depends on the device's `video-av1` decoder (Android 14+), so treat it separately.

### 2. Flatpak apps get no hardware decode at all

`guest/mesa/build.sh:20-21` leaves the VA driver out of the Flatpak GL extension because its socket is in the session's `/tmp`, which the Flatpak sandbox does not share. Closing this needs a socket path Flatpak can reach, or `--filesystem=/tmp`. Unmeasured whether Flathub players are common enough here to be worth it.

### 3. Flatpak GL only on the branches we build

The extension exists for the Freedesktop branches `Component.kt` lists (25.08, 26.08). Without it `container/src/main/assets/desktop/droidnux-bwrap:297` sets `LIBGL_ALWAYS_SOFTWARE=1`, and `droidnux-flatpak-gl:10-11` names Telegram's GNOME 51 as rendering in software. Work: build more branches, or detect the runtime an app asks for and say so instead of silently going to software.

### 4. Firefox keeps software video decode (decided, no reason recorded)

`container/src/main/assets/desktop/firefox-prefs.js:2` sets `media.hardware-video-decoding.enabled=false`, and `droidnux-session:190-191` only says "Firefox keeps software decoding". **No reason is recorded anywhere in the repo**, so treat this as a deliberate but undocumented choice. Firefox renders on the GPU (WebRender) but decodes on the CPU, and installs `libavcodec61` for that (`DesktopEnvironment.kt:206-207`: "H.264 and AAC for Firefox: its bundled decoders cover only VP8/VP9/AV1/Opus/Vorbis"). Two things to do here, in order: record the reason in the prefs file, then measure whether VA-API decode is actually worse before changing it.

### 5. No encoding, no VA-API post-processing

No `VAEntrypointEnc*` anywhere, and `PutSurface`, `PutImage`, subpictures, `Lock/UnlockSurface`, display attributes all return `VA_STATUS_ERROR_UNIMPLEMENTED` (`droidnux_drv_video.c:1167`, `1204-1231`); `QuerySubpictureFormats` returns 0. Consequences worth documenting in the app rather than fixing: `ffmpeg -vaapi` encode is software, and `mpv --vo=vaapi` with OSD subpictures cannot work — mpv must use its own GL vo and import the NV12 dma-buf. Surfaces are NV12/YUV420 linear, `MAX_SIZE 8192`, no imported memory (lines 537-552), so 10-bit and 4:2:2 are out.

Encoding is a much larger job than decode (MediaCodec encoders, format setup, rate control) and does not look like the next step.

### 6. GLES 1.1 is not available on the GPU

`guest/mesa/build.sh:78` builds `-Dgles1=disabled` (Zink has no GLES 1). Those apps get the distro's llvmpipe or fail. Cheap to confirm with a GLES 1 app; cheap to fix only if the distro's vendor path can serve it, which needs checking.

### 7. CPU copies on the frame path (not software rendering, but CPU work)

The compositor zero-copies only buffers it recognizes as its own: single plane, linear, `ARGB8888/XRGB8888`, offset 0 (`display/src/main/cpp/wl/dmabuf.c:185-197`, `213`, `242`). Everything else — wl_shm clients (Cairo and software GTK backends), foreign dma-bufs, modifiers, other formats — is mmap'd and damage-copied per frame (`display/src/main/cpp/core/presenter.cpp:215-289`). `dmabuf.c:244-245` logs which path each buffer takes (`app buffer, no copies` vs `copied by the CPU`), so this is measurable per client without new instrumentation. `linux-dmabuf` advertises linear formats only, and drops to version 3 plus "software EGL" when the format table or GPU node is missing (`dmabuf.c:419-421`).

### 8. No real DRM/KMS (a constraint, not a gap to close)

`/dev/dri/renderD128` is a fake node mapped onto KGSL (`Burrow.kt:74-120`), and KGSL answers only `DRM_IOCTL_VERSION` with "kgsl" (`trap.c:723-726`) so Turnip's msm probe skips it and Mesa's loader still reports a driver. Without that node, `Burrow.kt:76-79` notes EGL falls back to software and Firefox blocklists WebRender. Anything needing real DRM ioctls (real DRI3 buffers, KMS planes) cannot work; keep this in mind before promising a feature.

## GPU-side handicaps already worked around

Not software fallbacks, but relevant when changing the GPU path:

- `guest/mesa/patches/0001` and `0007`: Turnip on KGSL never attaches fences to dma-bufs, so WSI waits explicitly.
- `0006`: Zink's flush-thread poll blocked every KWin frame (~5 ms at 120 Hz); fixed by reading a retired timestamp.
- `0008`: KGSL allocation is ~0.35 ms/MiB, so KWin resizes cost 25-40 ms; a 256 MiB BO cache holds freed buffers longer.
- `0009` plus `display/src/main/cpp/wl/server.c:389-412`: KGSL's governor pins the nested desktop at its lowest clock (74 vs 107 fps while dragging); a 1 s mtime boost file fixes it, and boosting all the time cost 46% more power.
- `droidnux-session:234-236`: `KWIN_NO_TIMER_QUERY=1`, because Turnip on KGSL has no calibrated timestamps and Zink answers `GL_TIMESTAMP` with a GPU round trip.
- Samsung needs `FD_DEV_FEATURES=enable_tp_ubwc_flag_hint=1` (`droidnux-session:184-186`).

## Current state

- Working branch `feature/gpu-acceleration`, based on `external-monitor` (`406cdd5`).
- The first commit is `2cb3efc`: adds `droidnux-gpu-check`, its documentation, and the Chrome/libpci fix in DroidNux's `Burrow.kt`. The fix conditionally binds an empty folder over Android's unreadable `/sys/bus/pci/devices`; no Burrow C-submodule change is involved.
- Chrome 158 Flatpak was verified on the OnePlus (Adreno 840): GPU process crash count 0; `chrome://gpu` reports `GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.2.5)` and hardware compositing/WebGL/WebGPU. The same status lists video decode as hardware accelerated, but `vaInitialize failed` and YouTube's AV1 is decoded on the CPU.
- Untracked local notes: `research/burrow-vs-droiddeck.md`, `research/phone-folders-in-home.md`, and `work/`.
- `research/burrow-vs-droiddeck.md:226-235` says GPU and frame pacing are **not measured** yet: "a fair comparison needs the same resolution… Next: glmark2/vkcube + SurfaceFlinger timing." So "hardware" here means the driver is selected, not that it was measured to be faster.

## Working plan

Keep the Chrome/libpci rendering fix independent from video decode. The remaining work is likely two separate tracks:

1. **Measure first.** Confirm what Chrome actually decodes (`chrome://media-internals` → `kVideoDecoderName`), what `vainfo` advertises, and which clients take the CPU-copy path. Measure `glmark2`/`vkcube` and frame pacing before claiming a performance win.
2. **Flatpak VA-API.** Decide how to expose the VA socket and include `droidnux_drv_video.so` in the Flatpak GL extension. This must account for the sandbox's private `/tmp` and the socket owner/permissions. The driver currently advertises VP9 only; H.264/HEVC/AV1 need separate work.
3. **Codec reality.** YouTube commonly serves AV1 (`av01…`) to Chrome. VP9-only VA-API cannot hardware-decode it; either force VP9 where possible or add AV1/MediaCodec decode. Do not count "Video Decode: Hardware accelerated" in `chrome://gpu` as proof that the current stream is hardware-decoded.
4. **H.264 and VA entry points.** Only tackle H.264 in `guest/va/droidnux_drv_video.c` after the SPS/PPS protocol question is resolved; encoding and post-processing remain out of scope.

## Investigation inputs

The repository survey and online research are being collected here. Add findings with file:line or URL evidence, and mark whether each claim was read from code, measured on the device, or inferred.

## Notes on verifying claims

Verified by reading the code: the profile list, the codec mapping, the session environment, the Flatpak software fallback, the disabled Firefox decoding, the unimplemented VA entrypoints, the GLES 1 build flag.

Not verified: every performance number above comes from patch comments, not from a measurement taken now. ~~Chromium's GPU process landing on Zink~~ Verified 2026-12-03 on the OnePlus (Adreno 840): Chrome 158 Flatpak's GPU process exited with status 1 when it loaded libpci against Android's unreadable `/sys/bus/pci/devices`; after Burrow binds an empty folder over that path, `chrome://gpu` reports `GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.2.5)` and compositing, WebGL and WebGPU are hardware accelerated. The status still says video decode hardware accelerated while the GPU process logs `vaInitialize failed`; actual decode is unverified.
