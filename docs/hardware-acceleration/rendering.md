# Rendering paths

What the guest draws, where it is drawn, and which buffers take the CPU path.
Claims are marked **[code]**, **[device]** or **[inferred]**.

## The one gate

`container/src/main/assets/desktop/droidnux-session:174-203` decides the whole desktop:

```sh
MESA=@MESA_PREFIX@
if [ -f "$MESA/droidnux-mesa.version" ] && [ -e /dev/kgsl-3d0 ]; then
    ... MESA_GPU=1, LD_LIBRARY_PATH, VK_DRIVER_FILES,
        __GLX_VENDOR_LIBRARY_NAME=droidnux,
        __EGL_VENDOR_LIBRARY_FILENAMES=...50_droidnux.json,
        MESA_LOADER_DRIVER_OVERRIDE=zink, GALLIUM_DRIVER=zink
else
    echo "GPU: software rendering ..."
    export LIBGL_DRI3_DISABLE=1
fi
```

There is no partial path: Turnip is freedreno-only, Zink needs Vulkan, and Mali/PowerVR get
llvmpipe for KWin, Plasma, every GL app and WebRender. `README.md:48` states Adreno as a
requirement rather than a gap. **[code]**

## Paths

| Path | Status | Evidence |
|---|---|---|
| KWin/Plasma compositing | Hardware; EGL/GBM into app-allocated AHardwareBuffers, zero-copy to SurfaceFlinger. Frame rate/power not re-measured. | `droidnux-session:204-209`, `guest/mesa/patches/0004-...patch`, `display/src/main/cpp/core/allocator.h`, `display/src/main/cpp/wl/dmabuf.c:242-245`, `display/src/main/cpp/core/presenter.cpp:291-335` |
| Guest Vulkan | Hardware through Turnip on KGSL. | `droidnux-session:179`, `guest/mesa/build.sh:75-77`, `patches/0003-...patch` |
| Guest OpenGL/GLX/EGL | Hardware through Zink on Turnip. | `droidnux-session:180-183`, `guest/mesa/build.sh:77-80` |
| Xwayland/X11 apps | Hardware when the gate passes; otherwise software fallback with `LIBGL_DRI3_DISABLE=1`. Whether DRI3 is true zero-copy is unverified. | `droidnux-session:246`, `droidnux-session:197-202` |
| GBM/AHardwareBuffer path | Zero-copy only for single-plane, linear, offset-0 ARGB8888/XRGB8888 buffers the app allocated; everything else is mmap'd and CPU-copied. | `display/src/main/cpp/wl/dmabuf.c:185-245`, `display/src/main/cpp/core/presenter.cpp:215-289` |
| Cursor and presentation | Separate `ASurfaceControl` hardware layers; the app only presents. | `display/src/main/cpp/core/presenter.cpp:160-195,337-392,623-692` |
| Flatpak GL | Hardware only when the runtime branch has `org.freedesktop.Platform.GL.droidnux`; otherwise `LIBGL_ALWAYS_SOFTWARE=1`. | `droidnux-bwrap:42-61,282-297`, `droidnux-flatpak-gl:1-30`, `Component.kt:52-62`; see [Flatpak](flatpak.md) |
| Firefox rendering | Hardware Zink/WebRender; decode is separate and software by preference. | `droidnux-session:184-186`; see [Video](video.md) |
| Chrome/Chromium rendering | Hardware after the libpci fix; measured on Adreno 840. | `Burrow.kt:28-29,66-73,88-100`; see [Chrome](chrome.md) |
| GLES 1.1 | Software/unavailable; Zink has no GLES1. | `guest/mesa/build.sh:78` |
| Fake DRM/KGSL | Constraint: `/dev/dri/renderD128` is a KGSL stand-in; only `DRM_IOCTL_VERSION` is answered. | `Burrow.kt:102-148`, `container/src/main/cpp/burrow/src/trap.c:52,68-71,723-753` |

## Buffers and copies

The compositor accepts a client buffer without copying only when it is single-plane, linear,
`ARGB8888`/`XRGB8888`, at offset 0, and was allocated by the app's allocator
(`display/src/main/cpp/wl/dmabuf.c:185-245`). Everything else — `wl_shm` clients, foreign
dma-bufs, modifiers, other formats — is mmap'd and damage-copied by the CPU
(`display/src/main/cpp/core/presenter.cpp:215-289`). `dmabuf.c:244-245` logs each choice as
`app buffer, no copies` or `copied by the CPU`, which makes the per-client path measurable
without new instrumentation.

`linux-dmabuf` advertises linear formats only. It drops to version 3 plus "software EGL" when
the format table or GPU node is missing (`dmabuf.c:415-422`). The cursor and desktop are separate
`ASurfaceControl` layers; the Android side only presents them (`presenter.cpp:160-195`).

## Constraints and GPU-side handicaps

These are not software fallbacks, but they matter when changing the path:

- **Fake DRM.** `/dev/dri/renderD128` is a bind of `/dev/kgsl-3d0`; KGSL answers only
  `DRM_IOCTL_VERSION` (`burrow/src/trap.c:723-753`). Anything needing real DRM/KMS ioctls — real
  DRI3 buffers, KMS planes — cannot work. Keep this in mind before promising a feature. Mesa 26.3
  logs `zink: failed drmPrimeFDToHandle` when it tries to turn an exported dma-buf into a KMS
  handle; the call returns false and the caller falls back. It is noisy, not a software fallback:
  KWin, plasmashell and SolidCraft still load `libvulkan_freedreno.so`. **[code/device]**
- **No fences from KGSL.** Turnip never attaches fences to dma-bufs; WSI waits explicitly
  (`guest/mesa/patches/0001`, `0007`).
- **Zink poll.** The flush-thread poll blocked every KWin frame (~5 ms at 120 Hz). Mesa 26.3.1
  upstreamed the retired-timestamp poll (`kgsl_poll_timestamp`), so patch `0006` is dropped.
- **Allocation cost.** KGSL allocation is ~0.35 ms/MiB; KWin resizes cost 25-40 ms. Patch `0008`
  keeps freed buffers in a 256 MiB cache.
- **KGSL governor.** The nested desktop can sit at 74 instead of 107 fps while dragging; patch
  `0009` plus `display/src/main/cpp/wl/server.c:389-412` use a 1 s mtime boost. Boosting always
  cost 46% more power (comment, not re-measured).
- **No calibrated timestamps.** Turnip/KGSL has none, so `droidnux-session:234-236` sets
  `KWIN_NO_TIMER_QUERY=1`; otherwise Zink answers `GL_TIMESTAMP` with a GPU round trip.
- **Samsung UBWC hint.** `FD_DEV_FEATURES=enable_tp_ubwc_flag_hint=1` is needed on Samsung KGSL;
  without it Firefox's WebRender flashes while scrolling (`droidnux-session:184-186`).
- **GLES 1.1.** `guest/mesa/build.sh:78` builds `-Dgles1=disabled`. Apps needing GLES 1 get the
  distro's llvmpipe or fail. Confirm with a GLES 1 app before changing the build.

All performance numbers above come from patch comments unless marked otherwise; re-measure before
using them as a comparison. The Chrome rendering result is in [Chrome](chrome.md); the video
paths are in [Video](video.md).
