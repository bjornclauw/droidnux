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

### 4. Firefox keeps software video decode (reason exists, measurement still missing)

`container/src/main/assets/desktop/firefox-prefs.js:2` sets `media.hardware-video-decoding.enabled=false`, and `droidnux-session:190-191` only says "Firefox keeps software decoding". The reason **is** recorded in `DesktopEnvironment.kt:609-611`: "VA-API decoding through the app costs Firefox more CPU than software (it reimports every frame), so it stays off there (PLAN.md, phase 2)." The referenced `PLAN.md` does not exist in the current tree, so the citation is stale. Firefox renders on the GPU (WebRender) but decodes on the CPU, and installs `libavcodec61` for that (`DesktopEnvironment.kt:206-207`: "H.264 and AAC for Firefox: its bundled decoders cover only VP8/VP9/AV1/Opus/Vorbis"). Keep the prefs file's comment and measure `media.hardware-video-decoding.enabled=true` against software on VP9 before changing the default; the reason should be copied into the prefs file itself.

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

- Working branch `feature/gpu-acceleration`, based on `external-monitor` (`406cdd5`), pushed to `origin/feature/gpu-acceleration`.
- Commits: `2cb3efc` adds `droidnux-gpu-check`, its documentation, and the Chrome/libpci fix in DroidNux's `Burrow.kt`; `cd9ac2a` adds this working document. The fix conditionally binds an empty folder over Android's unreadable `/sys/bus/pci/devices`; no Burrow C-submodule change is involved.
- Chrome 158 Flatpak was verified on the OnePlus (Adreno 840): GPU process crash count 0; `chrome://gpu` reports `GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.2.5)` and hardware compositing/WebGL/WebGPU. The same status lists video decode as hardware accelerated, but `vaInitialize failed` and YouTube's AV1 is decoded on the CPU.
- Untracked local notes: `research/burrow-vs-droiddeck.md`, `research/phone-folders-in-home.md`, and `work/`.
- `research/burrow-vs-droiddeck.md:226-235` says GPU and frame pacing are **not measured** yet: "a fair comparison needs the same resolution… Next: glmark2/vkcube + SurfaceFlinger timing." So "hardware" here means the driver is selected, not that it was measured to be faster.

## Working plan

Keep the Chrome/libpci rendering fix independent from video decode. The remaining work is likely two separate tracks:

1. **Measure first.** Confirm what Chrome actually decodes (`chrome://media-internals` → `kVideoDecoderName`), what `vainfo` advertises, and which clients take the CPU-copy path. Measure `glmark2`/`vkcube` and frame pacing before claiming a performance win.
2. **Flatpak VA-API.** Decide how to expose the VA socket and include `droidnux_drv_video.so` in the Flatpak GL extension. This must account for the sandbox's private `/tmp` and the socket owner/permissions. The driver currently advertises VP9 only; H.264/HEVC/AV1 need separate work.
3. **Codec reality.** YouTube commonly serves AV1 (`av01…`) to Chrome. VP9-only VA-API cannot hardware-decode it; either force VP9 where possible or add AV1/MediaCodec decode. Do not count "Video Decode: Hardware accelerated" in `chrome://gpu` as proof that the current stream is hardware-decoded.
4. **H.264 and VA entry points.** Only tackle H.264 in `guest/va/droidnux_drv_video.c` after the SPS/PPS protocol question is resolved; encoding and post-processing remain out of scope.

## Repository investigation — 2026-12-03

Method: read-only code review on this branch. Claim tags: **[code]**, **[device]**, **[inferred]**.

### Rendering paths

| Path | Status | Evidence |
|---|---|---|
| KWin/Plasma compositing | Hardware; EGL/GBM into app-allocated AHardwareBuffers, zero-copy to SurfaceFlinger. Performance not re-measured. | `droidnux-session:204-209`, `guest/mesa/patches/0004-...patch`, `display/.../core/allocator.h`, `display/.../wl/dmabuf.c:242-245`, `display/.../core/presenter.cpp:291-335` |
| Guest Vulkan | Hardware through Turnip on KGSL. | `droidnux-session:179`, `guest/mesa/build.sh:75-77`, `patches/0003-...patch` |
| Guest OpenGL/GLX/EGL | Hardware through Zink on Turnip. | `droidnux-session:180-183`, `guest/mesa/build.sh:77-80` |
| Xwayland/X11 apps | Hardware when the session gate passes; otherwise software fallback with `LIBGL_DRI3_DISABLE=1`. Whether DRI3 is true zero-copy is unverified. | `droidnux-session:246`, `droidnux-session:197-202` |
| GBM/AHardwareBuffer path | Zero-copy only for single-plane, linear, offset-0 ARGB8888/XRGB8888 buffers the app allocated; everything else is mmap'd and CPU-copied. | `display/.../wl/dmabuf.c:185-245`, `display/.../core/presenter.cpp:215-289` |
| Cursor and presentation | Separate `ASurfaceControl` hardware layers; the app only presents. | `display/.../core/presenter.cpp:160-195,337-392,623-692` |
| Flatpak GL | Hardware only when the runtime branch has `org.freedesktop.Platform.GL.droidnux`; otherwise `LIBGL_ALWAYS_SOFTWARE=1`. | `droidnux-bwrap:42-61,282-297`, `droidnux-flatpak-gl:1-30`, `Component.kt:52-62` |
| Firefox rendering | Hardware Zink/WebRender. | `droidnux-session:184-186`; decode is separate and software by preference |
| Chrome/Chromium rendering | Hardware after the libpci fix; measured on Adreno 840. | `Burrow.kt:28-29,66-73,88-100`; `chrome://gpu` below |
| GLES 1.1 | Software/unavailable; Zink has no GLES1. | `guest/mesa/build.sh:78` |
| Fake DRM/KGSL | Constraint: `/dev/dri/renderD128` is a KGSL stand-in; only `DRM_IOCTL_VERSION` is answered. | `Burrow.kt:102-148`, `container/.../burrow/src/trap.c:52,68-71,723-753` |

### Video decode

`guest/va/droidnux_drv_video.c` advertises exactly one profile and one entry point:

- `441` `VAProfileVP9Profile0`; `457-463` `VAEntrypointVLD` only.
- `745` maps only VP9; `400-437` forwards the VP9 bitstream.
- Surfaces are NV12/YUV420 linear, max 8192, no imported memory (`537-578`).
- Encoding and VA post-processing are unimplemented (`1167`, `1204-1231`).
- The app can already instantiate MediaCodec H.264: `DNX_VIDEO_H264 = 2` in `video_protocol.h:28-31` and `video/avc` in `video_decoder.cpp:84-89`, but the guest driver never sends codec 2.
- The video socket is `/tmp/.droidnux-video` by default (`video_protocol.h:23`; `droidnux_drv_video.c:222-234`).

| Codec | Native VA-API / mpv | Firefox ESR | Chrome Flatpak | Flatpak players |
|---|---|---|---|---|
| VP9 | Hardware (only profile) | Software by preference | Hardware only if VA driver reaches sandbox; AV1 YouTube not | No VA driver today |
| H.264 | Software; profile not advertised | Software (`libavcodec61`) | Unverified actual decoder; app side exists | No |
| HEVC | Software; no profile | Software | Unverified; no protocol enum | No |
| AV1 | Software; no `DNX_VIDEO_AV1` | Bundled Dav1d software | YouTube AV1 software | No |
| Encode/post | Unimplemented | n/a | n/a | n/a |

### Diagnostics and measurement

`droidnux-gpu-check` covers the EGL renderer, per-process Turnip/render-node/software signals, Chrome's `--use-gl=disabled` fallback, KWin's support information and `vainfo` profiles. It does **not** measure FPS, frame pacing, power, the active video decoder, or per-client CPU-copy paths.

Useful checks:

```sh
droidnux-gpu-check
droidnux-gpu-check chrome
qdbus6 org.kde.KWin /KWin supportInformation
# Chrome page: chrome://gpu (renderer/compositing)
# Chrome stream: chrome://media-internals -> kVideoDecoderName
# Firefox: about:support -> Graphics
sudo apt install mesa-utils libva-utils vulkan-tools
glxinfo -B; vulkaninfo --summary; vainfo
adb logcat -s DroidNux.WL   # app buffer, no copies / copied by the CPU
```

The app's stats overlay gives FPS and `frameMs`/max from the presenter, but the comment at `DesktopActivity.kt:1056` warns it is damage-copy + submit, not the whole pipeline. GPU busy/clock comes from KGSL sysfs and only exists on Adreno (`Stats.kt:136-154`).

### Flatpak socket exposure

The app creates `.droidnux-ahb`, `.droidnux-video`, `.droidnux-audio`, `.droidnux-camera` and `.droidnux-gpu-boost` under the guest `/tmp` (`display/.../wl/server.c:558-565`). Flatpak has a private `/tmp`, and `droidnux-bwrap` deliberately drops the session's GPU variables, including `DROIDNUX_AHB_SOCKET` and `LIBVA_*`, when the Flatpak runtime has a different `/usr` (`droidnux-bwrap:42-61,282-297`). It only sets the GL extension variables. The Flatpak GL extension build omits the VA driver (`guest/mesa/build.sh:17-21,84-95`).

The session's current Flatpak override exposes home, `/sdcard` and `/mnt/media_rw`, not `/tmp` (`droidnux-session:338-339`). Binding `/tmp` wholesale would expose every session socket, including Wayland, the IM socket, the keymap and the journal socket; a scoped bind of the single VA/AHB directory plus ownership and size limits is required. The AHB protocol passes dma-bufs with `SCM_RIGHTS` and keeps one connection per buffer; exposing it widens the attack surface and needs release/limit auditing. `/dev/kgsl-3d0` also needs `--device=all` or an explicit device bind for Flatpak.

### Prioritized work

**P0 — measure before code**

1. Play YouTube AV1 and a VP9 stream in Chrome; record `chrome://media-internals` `kVideoDecoderName`, dropped frames and CPU.
2. Install `libva-utils`; run `vainfo` inside the guest and inside `flatpak run --command=sh`; map profiles.
3. Run `mpv --hwdec=vaapi --msg-level=vd=v` on VP9 and H.264; confirm `Using hardware decoding (vaapi)` only for VP9.
4. Use `DroidNux.WL` logs to count per-client CPU-copy paths.
5. Measure `glmark2`/`vkcube` at a fixed 1920x1080 virtual display plus the stats overlay; do not claim a performance win before this.

**P1 — functional gaps**

- H.264: add `VAProfileH264High`/VLD parsing and decide SPS/PPS transport. The app's `DNX_VIDEO_H264` exists, but `video_decoder.cpp:156-162` sets MediaFormat once at `DNX_VIDEO_OPEN`; choose a new CSD message or driver-side prepend before writing code.
- Flatpak VA/AHB: scoped socket bind + VA driver in the extension + `LIBVA_*` in `GL_EXTENSION_VARIABLES`; do not use `--filesystem=/tmp`.
- Firefox: the reason for software decode is in `DesktopEnvironment.kt:609-611` (VA reimport costs CPU); record it in `firefox-prefs.js`, then A/B measure before changing.
- Flatpak branches: build more branches or warn when the runtime lacks the extension instead of silently taking `LIBGL_ALWAYS_SOFTWARE=1`.

**P2 — later/out of scope for the first merge**

HEVC; AV1/MediaCodec; GLES1; encoding/post-processing; 10-bit/4:2:2; explicit sync (`linux-drm-syncobj-v1` vs the current acquire-fence/one-latch hold).

### Open questions

1. H.264 initialization data: protocol message vs driver caching and prepending?
2. Flatpak socket scope: per-socket bind, containing directory, or `/run` path? Who owns permissions and cleans stale sockets?
3. Firefox: keep software decode permanently or set a measured threshold to flip it?
4. AV1: force VP9 on YouTube, or invest in AV1/MediaCodec and SharedImage import?
5. Which Flatpak runtime branches are actually in use, and which should be built?
6. What metric defines a win: `glmark2`, `vkcube`, drag FPS (74→107 in the KGSL boost comment), dropped frames, or power?

### Corrections to the earlier handoff

- The Firefox decode reason **is** recorded in `DesktopEnvironment.kt:609-611`; the handoff's "no reason recorded" is stale. The referenced `PLAN.md` does not exist in the tree.
- `README.md` overclaimed H.264/HEVC/AV1 hardware decode; it now says VP9 hardware, other codecs CPU.
- Chrome hardware depends on the Flatpak runtime branch having DroidNux's GL extension; otherwise it silently falls back to software.
- The Chrome fix is DroidNux app-layer bind policy in `Burrow.kt`; the Burrow C submodule is unchanged and clean at `305b759`. DroidDeck has the same libpci workaround in its own runtime (`docs/development/x86-64-steam-client.md:128-132`, `LinuxRuntime.java:310-312,346-363`); xdesx does not use it.
- Measured EGL config finding from the device: a minimal `eglChooseConfig` for RGB8 selected a 10-bit visual (`0x30335258`) and `eglCreateWindowSurface` returned `EGL_BAD_MATCH`; RGB8+alpha8 selected ARGB8888 (`0x34325241`) and the window surface worked. This is a separate Chromium/ANGLE hazard if it ever uses window surfaces again, not the cause of the libpci crash.

## Online research — 2026-12-03

Method: `webfetch` only on primary sources (GitHub raw/API, Flatpak docs, Mesa docs, Chromium docs); no web search. The online pass could not fetch DroidDeck's code search, but the local repository clone confirms the libpci fix above.

### DroidDeck and xdesx

- **DroidDeck** (`https://github.com/Droid-Deck/DroidDeck`): its `LinuxRuntime.java` binds an empty folder over `/sys/bus/pci/devices` when unreadable; its x86-64 Steam client notes describe the same Chromium GPU-process exit. It also uses adrenotools/Turnip tzsts and has Venus/Gamescope workflows. Its Chrome-specific flags were not established online; do not copy assumptions.
- **xdesx** (`https://github.com/n2ray/xdesx`) is the closest working reference for Chrome on an Android-hosted Linux desktop. It uses **X11**, ANGLE/GL via Zink/Turnip, and a private Chrome launcher:
  - `linux/packages/xdesk-core/usr/lib/xdesk/chrome-zink.sh` sets `MESA_LOADER_DRIVER_OVERRIDE=zink`, `ZINK_DESCRIPTORS=lazy`, `TU_DEBUG=sysmem`, then flags including `--no-sandbox --ozone-platform=x11 --use-gl=angle --use-angle=gl --ignore-gpu-blocklist --disable-features=Vulkan,... --enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL,... --hardware-video-device-path=/dev/kgsl-3d0`.
  - It gates this on Adreno 830, a termux-va socket/revision and private libraries; it is not a generic all-device path.
  - It uses private `libxdesk-dri3.so`, a GLX wrapper and a `RTLD_LOCAL` VA entry library (`linux/chrome-zink/dri3.cc`, `glx.cc`, `va.cc`) to rewrite legacy DRI3 pixmaps, hide `GLX_OML_sync_control` when it would disturb video deadlines, and keep Mesa/VA symbols separate.
  - Its 2026-11-23 test on Adreno 830, Chrome 158, Mesa 27.0.0-devel reports **41-42 page fps, 33-34% dropped** in a heavy WebGL+VP9/H.264 test, renderer `ANGLE OpenGL / Zink / Turnip`, Chrome `VaapiVideoDecoder`. This is a working but still imperfect path.
  - Its vendor WSI route loads the Qualcomm Vulkan HAL through `taowen/libhybris` and per-process transitions; the Aquarium test measured about 20 fps vendor vs 16 fps Turnip. This is deep and not needed for the first DroidNux fix.
- **Portable lesson:** the libpci/empty-PCI bind and the default Wayland ANGLE path were enough for DroidNux Chrome. xdesx's private X11/DRI3/VA stack is a possible later route for video and driver isolation, not a prerequisite for rendering.

### Chromium, ANGLE and Flatpak

- Chromium's `chrome://gpu` is feature/blocklist state; `chrome://media-internals` is the per-stream decoder. `VaapiVideoDecoder` is hardware; `FFmpegVideoDecoder`/`Dav1dVideoDecoder` is software.
- Chromium docs list software decoders (FFmpeg/Libvpx/Libaom) and hardware decoders (Vaapi/MediaCodec); `AcceleratedVideoDecodeLinux` is an experiment on Linux, not default-on like ChromeOS (`media/base/media_switches.cc`).
- Flatpak docs: GL is `org.freedesktop.Platform.GL`; VA-API extensions are runtime-provided; sandbox permissions require `--device=dri`/`--device=all`, explicit `--filesystem` for sockets, and `/tmp` is private (`docs.flatpak.org/en/latest/extension.html`, `sandbox-permissions.html`, `under-the-hood.html`).
- Flathub Chromium/Chrome manifests use `--device=all`, IPC, X11/Wayland sockets and bundled codecs; a custom GL/VA extension or scoped bind is the portable way to inject DroidNux drivers.
- **Termux:VA** (`lfdevs/termux-va`) is another MediaCodec-to-VA-API bridge: `LIBVA_DRIVER_NAME=termuxva`, `TERMUX_VA_BRIDGE=1`, `TERMUX_VA_GPU_BACKEND=kgsl`, `MESA_LOADER_DRIVER_OVERRIDE=kgsl`, `TURNIP_KMD=kgsl`; it supports AVC/HEVC/VP9/AV1 depending on the SoC and uses `--hardware-video-device-path=/dev/kgsl-3d0`. It is relevant as a design/reference and possible component, but licensing/integration with DroidNux is not decided.
- YouTube offers `avc1`, `vp9` and `av01`; AV1 is preferred at higher resolutions. A VP9-only VA driver cannot hardware-decode AV1; forcing VP9 (extension/test parameter) is a cheap mitigation, but H.264 hardware would still need the H.264 driver work.
- AV1 hardware import into Chromium SharedImage is the hard part. xdesx's `av1-limit`, `av1-original-obu`, `prime-vpp-wait` and `external-video` work are evidence that this is a project, not a flag.

### Recommended order from the research

1. Keep the libpci fix and default Wayland ANGLE path; verify `chrome://gpu` remains stable after Flatpak/session restarts.
2. Confirm `vainfo` and `chrome://media-internals` before changing video code.
3. Force VP9 or measure software AV1; do not assume the `chrome://gpu` banner is per-stream.
4. For video, first try a scoped Flatpak VA socket + VA driver in the GL extension with the existing VP9 path; only then port xdesx's private DRI3/GLX pieces or add MediaCodec/AV1.
5. Keep vendor-WSI and AV1/SharedImage as separate, higher-risk projects.

### Source list

- DroidDeck: `https://github.com/Droid-Deck/DroidDeck`, `docs/development/x86-64-steam-client.md`, `app/src/main/java/com/droiddeck/launcher/runtime/LinuxRuntime.java`
- xdesx: `https://github.com/n2ray/xdesx`, `linux/chrome-zink/README.md`, `linux/packages/xdesk-core/usr/lib/xdesk/chrome-zink.sh`, `linux/chrome-zink/{dri3,glx,va}.cc`, `linux/vendor-wsi/README.md`
- Chromium: `https://www.chromium.org/audio-video/`, `https://www.chromium.org/developers/design-documents/video/`, `https://peter.sh/experiments/chromium-command-line-switches/`
- Flatpak: `https://docs.flatpak.org/en/latest/extension.html`, `https://docs.flatpak.org/en/latest/sandbox-permissions.html`, `https://docs.flatpak.org/en/latest/under-the-hood.html`
- Flathub Chromium: `https://github.com/flathub/org.chromium.Chromium`
- Termux:VA: `https://github.com/lfdevs/termux-va`, `doc/user-guide.md`, `doc/developer-guide.md`, `doc/compatibility.md`
- Mesa: `https://docs.mesa3d.org/drivers/freedreno.html`, `https://docs.mesa3d.org/drivers/zink.html`, `https://docs.mesa3d.org/envvars.html`
- Burrow: `https://github.com/RickyTr99/burrow`, `README.md`
- DroidNux: `https://github.com/RickyTr99/droidnux`, `README.md`

The document is deliberately broad. If the video/Flatpak material outgrows this page, split it into a `docs/hardware-acceleration/` library with this page as the index and measurement checklist.

## Notes on verifying claims

Verified by reading the code: the profile list, the codec mapping, the session environment, the Flatpak software fallback, the disabled Firefox decoding, the unimplemented VA entrypoints, the GLES 1 build flag.

Not verified: every performance number above comes from patch comments, not from a measurement taken now. ~~Chromium's GPU process landing on Zink~~ Verified 2026-12-03 on the OnePlus (Adreno 840): Chrome 158 Flatpak's GPU process exited with status 1 when it loaded libpci against Android's unreadable `/sys/bus/pci/devices`; after Burrow binds an empty folder over that path, `chrome://gpu` reports `GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.2.5)` and compositing, WebGL and WebGPU are hardware accelerated. The status still says video decode hardware accelerated while the GPU process logs `vaInitialize failed`; actual decode is unverified.
