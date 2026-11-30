# External-monitor frame synchronization: practice and precedents

Checked 2026-11-30. Question: is the one-display-frame hold (or `glFinish` in
KWin) the right way to stop the logout overlay flashing, and do DroidDeck,
xDesk and the wider Wayland/Android ecosystem do it differently?

## Answer

The diagnosis is right: KGSL attaches no implicit fence, so a buffer can be
latched while the GPU is still drawing it. The **best practice is explicit
synchronization**: export the dma-buf's fence as a `sync_file` and pass that fd
to Android as the acquire fence, instead of making the producer wait or holding
the frame for a fixed time.

DroidDeck does exactly this in its zero-copy path. xDesk uses EGL fences between
buffers and falls back to `glFinish` only when no fence is available. Our
one-frame hold and `glFinish` are both *safe fallbacks*, but they are not the
zero-tradeoff solution.

**Measured on the device (2026-11-30):** the external 1920x1080 KWin dma-buf
does export a fence on the host. `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` succeeded on
the first external frames, and passing that fd to
`ASurfaceTransaction_setBuffer()` removed the logout-overlay flash with the
one-frame hold disabled. No guest (KWin) patch was needed; the reverted
`glFinish` patch is not part of the fix.

## Primary sources

- Linux dma-buf UAPI, `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` / `IMPORT_SYNC_FILE`:
  <https://raw.githubusercontent.com/torvalds/linux/master/include/uapi/linux/dma-buf.h>
  The header documents the intended pattern: export a sync_file, render, import
  the render-complete sync_file into the dma-buf.
- Android NDK, `ASurfaceTransaction_setBuffer(..., int acquire_fence_fd)`:
  <https://developer.android.com/ndk/reference/group/native-activity#group___native_activity_1ga4f9175752d201d063178c83fd5643b23>
- Wayland `linux-drm-syncobj-v1` (explicit sync protocol):
  <https://wayland.app/protocols/linux-drm-syncobj-v1>
- KWin 6.3.6, `src/backends/wayland/wayland_egl_backend.cpp`:
  `WaylandEglPrimaryLayer::doEndFrame()` calls `glFlush()`, creates an
  `EGLNativeFence`, then `setPrimaryBuffer()`/`present()` without waiting or
  attaching the fence to the buffer. The cursor layer has the same pattern.
- Local project code: before this work, `display/src/main/cpp/core/presenter.cpp`
  passed `-1` to `ASurfaceTransaction_setBuffer`. It now passes the client
  frame's acquire fence (see "Measured on the device" above).

## DroidDeck (direct precedent)

Files: `C:\Users\Bjorn\Documents\GIT\DroidDeck\.worktrees\main\app\src\main\cpp\waylandcomp\`

- `ZERO_COPY_SPIKE.md` §3/§4: "Passing `-1` acquire fences with a buffer the GPU
  is still writing shows tearing or stale content; KGSL has no BO implicit sync,
  so the sync_file path ... is mandatory." The prototype's CPU wait is called
  out as the safe fallback.
- `src/ahb_swapchain.c:22-25` defines the dma-buf sync-file ioctls.
- `src/ahb_swapchain.c:192-226`, `ahb_swapchain_present()`:
  `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` -> acquire fd -> `sc_layer_present_ahb(...,
  acquire, ...)`; when export fails it logs and waits on the CPU instead.
- `src/ahb_swapchain.c:129-157`, `handle_released()`: imports SurfaceFlinger's
  release fence back into the dma-buf before releasing the buffer to the client.
- `src/sc_layer.c`, `sc_layer_present_ahb()`: `ASurfaceTransaction_setBuffer(tx,
  l->sc, ahb, acquire_fd)` and `ASurfaceTransaction_setOnComplete()` for the
  previous buffer's release fence.

This is the same class of problem as ours, one layer down: the producer's fence
is carried to SurfaceFlinger rather than waited on by the producer.

## xDesk / Lorie (same idea, EGL fences)

Files: `C:\Users\Bjorn\Documents\GIT\xdesx\lorie\src\main\cpp\lorie\`

- `renderer.cpp:50-55`: `waitForFence()` uses `eglClientWaitSyncKHR` with a
  100 ms timeout and logs a timeout instead of blocking forever.
- `renderer.cpp:1112-1114`, `:1286-1303`: `eglCreateSyncKHR(EGL_SYNC_FENCE_KHR)`
  + `glFlush()` + wait before reusing/reading a buffer.
- `tod-glamor.c:85-88`: two copies + fences avoid `glFinish`; `glFinish` is the
  fallback when no fence can be had. `:269-280` shows the `glFinish()` fallback.
- `buffer.c:60-124`: CPU access to a client dma-buf uses `DMA_BUF_IOCTL_SYNC`
  with a 50 ms timeout, and counts/report unsynced reads.

xDesk confirms that `glFinish` is acceptable as a fallback, but fences are the
optimized path.

## Implication for DroidNux

The host already has the dma-buf fd and the acquire-fence parameter. The
zero-tradeoff path is:

1. In the display server, on a new client frame, call
   `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` (flags `DMA_BUF_SYNC_READ`) and pass the
   returned fd to `ASurfaceTransaction_setBuffer()` instead of `-1`.
2. If export returns no fence, keep the one-frame hold (or a bounded CPU wait)
   as the fallback, with a one-time log like DroidDeck's. Implemented: the host
   holds exactly one latch only when the dma-buf has no fence, and the touchpad
   tab shows `fence` or `hold` next to the monitor's mode.
3. This was enough on the test device: the external KWin dma-buf exported a
   fence, so KWin did not need to attach `EGLNativeFence` explicitly and no
   guest component build was required. On another driver/version where export
   fails, attach the fence with `DMA_BUF_IOCTL_IMPORT_SYNC_FILE` or use explicit
   sync.
4. Explicit sync (`linux-drm-syncobj-v1`) is the standard Wayland answer and
   avoids both the CPU wait and the extra frame, but KWin 6.3.6's nested
   backend does not use it as a client; KWin 6.7 supports it.

## What may become outdated

- Kernel/device support for `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` (this report was
  checked against the current Linux UAPI, not the phone's kernel).
- KWin version and its client-side explicit-sync support (6.3.6 checked here).
- DroidDeck/xDesk are local checkouts; line numbers may move.
