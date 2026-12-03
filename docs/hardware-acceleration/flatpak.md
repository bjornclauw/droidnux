# Flatpak and the sandbox

Flatpak apps get DroidNux's Mesa through a GL extension, but not the video sockets. This page
records what is exposed today, why, and the design work left. Claims are **[code]**, **[device]**
or **[inferred]**.

## GL extension

`DroidNux` builds its Mesa twice:

- For the desktop: `/opt/droidnux/mesa`, selected by `droidnux-session`.
- For Flatpak: `org.freedesktop.Platform.GL.droidnux`, a separate runtime extension built by
  `guest/mesa/flatpak.sh` and installed per runtime branch by
  `container/src/main/assets/desktop/droidnux-flatpak-gl`.
- Branches currently listed in `Component.kt`: Freedesktop `25.08` and `26.08`.

`droidnux-bwrap` runs Flatpak's bubblewrap command. When the new root has a different `/usr`
(a Flatpak runtime), it removes the session's GPU variables, then adds the extension variables
(`VK_DRIVER_FILES`, `__EGL_VENDOR_LIBRARY_FILENAMES`, `MESA_LOADER_DRIVER_OVERRIDE=zink`,
`GALLIUM_DRIVER=zink`, `GBM_BACKENDS_PATH`, `FD_DEV_FEATURES`) and prepends the extension to
`LD_LIBRARY_PATH` (`droidnux-bwrap:42-61,282-297`). If the extension is missing, it sets
`LIBGL_ALWAYS_SOFTWARE=1`; Telegram's GNOME 51 runtime is the recorded example
(`droidnux-flatpak-gl:10-11`).

Chrome Flatpak's renderer is hardware after the libpci fix; see [Chrome](chrome.md). This does
not mean every runtime branch is covered or that video decode works. **[code]**

Mesa 26.3.1 fixed the Chrome MSRTSS snow at the source, so `droidnux-bwrap` no longer hides
`GL_EXT_multisampled_render_to_texture` from Chrome. The extension and the desktop session use the
same `mesa-26.3.1-dn1` base; see [Chrome](chrome.md). Other Flatpak apps and the software fallback
are unchanged.

## Why video sockets are missing

The app creates its sockets in the guest's `/tmp`:

```text
/tmp/.droidnux-ahb
/tmp/.droidnux-video
/tmp/.droidnux-audio
/tmp/.droidnux-camera
/tmp/.droidnux-gpu-boost
```

`display/src/main/cpp/wl/server.c:558-565` creates them from the host path of the guest `/tmp`.
Flatpak has a private `/tmp`; `droidnux-bwrap` deliberately drops `DROIDNUX_AHB_SOCKET` and the
`LIBVA_*` variables for a different `/usr`, and the Flatpak GL extension is built without
`droidnux_drv_video.so` (`guest/mesa/build.sh:17-21,84-95`). `droidnux-session` currently exposes
home, `/sdcard` and `/mnt/media_rw` to user Flatpaks, not `/tmp`
(`droidnux-session:338-339`). Result: **Flatpak video decode is software** even when the page is
hardware-rendered.

## Scoped exposure, not `/tmp`

`--filesystem=/tmp` would expose every session socket, including Wayland, the input-method
socket, the keymap and the journal socket. The needed change is narrower:

- bind only the VA/AHB directory or socket, with the correct owner and mode;
- mount a containing directory rather than a socket inode if the daemon recreates it;
- keep `/dev/kgsl-3d0` available through `--device=all` or an explicit device bind;
- ensure stale sockets are cleaned when a session ends.

The AHB protocol passes dma-bufs with `SCM_RIGHTS` and keeps one connection per buffer; exposing
it to sandboxed apps widens the attack surface. `droidnux-bwrap` is explicitly not a security
boundary (namespaces, seccomp and read-only mounts are not applied), so scoped mounts and limits
matter. **[code/inferred]**

A design still has to answer:

1. Socket directory: a Flatpak-visible path under `/run`/`XDG_RUNTIME_DIR`, or a per-app bind?
2. Who creates and owns it, and how do multiple runtimes share it?
3. Is the VA driver shipped in the GL extension, a separate extension, or a mounted host copy?
4. How are AHB/VA buffers limited and released so one sandboxed client cannot exhaust the
   allocator?

See [Video](video.md) for the codec side and [Roadmap](roadmap.md) for priority.
