# Research and references

External work that informs DroidNux. Marked **[verified]**, **[local code]** or **[inferred]**.

## DroidDeck

Repository: <https://github.com/Droid-Deck/DroidDeck>

- **[local code]** Its `docs/development/x86-64-steam-client.md:128-132` documents Chromium's
  GPU process loading `libpci`; an unreadable `/sys/bus/pci/devices` makes the process exit.
  `app/src/main/java/com/droiddeck/launcher/runtime/LinuxRuntime.java:310-312,346-363` binds an
  empty folder over that path when it is unreadable. This is the same workaround DroidNux now
  uses in `Burrow.kt`.
- The notes concern Steam's CEF/Chromium web helper on an Adreno 840; the path is generic to
  Chromium's GPU process.
- DroidDeck also carries adrenotools/Turnip tzsts and Venus/Gamescope workflows. Its
  Chrome-specific flags were not verified online; do not copy assumptions from its other GPU
  paths.

## xdesx

Repository: <https://github.com/n2ray/xdesx>

xdesx is the closest working reference for Chrome on an Android-hosted Linux desktop. It uses
**X11**, ANGLE/GL through Zink/Turnip, and a private Chrome launcher.

`linux/packages/xdesk-core/usr/lib/xdesk/chrome-zink.sh` sets:

```sh
MESA_LOADER_DRIVER_OVERRIDE=zink
ZINK_DESCRIPTORS=lazy
TU_DEBUG=sysmem
CHROME_FLAGS="--no-sandbox --ozone-platform=x11 --use-gl=angle --use-angle=gl \
  --ignore-gpu-blocklist \
  --disable-features=Vulkan,AcceleratedVideoDecodeLinuxZeroCopyGL,VaapiVideoMinResolutionForPerformance \
  --enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL,PlatformHEVCDecoderSupport \
  --hardware-video-device-path=/dev/kgsl-3d0"
```

It gates this on Adreno 830, a termux-va socket/revision and private libraries, so it is not a
generic all-device path. It uses `libxdesk-dri3.so`, a GLX wrapper and an `RTLD_LOCAL` VA entry
library (`linux/chrome-zink/dri3.cc`, `glx.cc`, `va.cc`) to rewrite legacy DRI3 pixmaps, hide
`GLX_OML_sync_control` when it disturbs video deadlines, and keep Mesa/VA symbols separate.
Its 2026-11-23 test on Adreno 830, Chrome 158, Mesa 27.0.0-devel reports 41-42 page fps and
33-34% dropped frames in a heavy WebGL+VP9/H.264 workload; the renderer was
`ANGLE OpenGL / Zink / Turnip` and Chrome reported `VaapiVideoDecoder`. It is working, but not a
clean “all hardware” result. **[verified]**

Its vendor-WSI route loads the Qualcomm Vulkan HAL through `taowen/libhybris`; the Aquarium test
measured about 20 fps vendor versus 16 fps Turnip. This is deep, driver-specific work and not
needed for the first DroidNux rendering fix. **[verified]**

The xdesx test results are useful for expectations, not as a DroidNux benchmark: Android host,
private Mesa, private X11 stack, different GPU.

## Termux:VA

Repository: <https://github.com/lfdevs/termux-va>

Another MediaCodec-to-VA-API bridge. Its developer guide documents:

```sh
LIBVA_DRIVER_NAME=termuxva
TERMUX_VA_BRIDGE=1
TERMUX_VA_GPU_BACKEND=kgsl
MESA_LOADER_DRIVER_OVERRIDE=kgsl
TURNIP_KMD=kgsl
```

It supports AVC/HEVC/VP9/AV1 depending on the SoC. Its user guide lists both X11 and Wayland
Chromium invocations, but the bridge uses a socket and a private driver. It is a design reference
and possible component; licensing and integration with DroidNux are not decided. **[verified]**

## Chromium, ANGLE and Flatpak

- Chromium's `chrome://gpu` is feature/blocklist state; `chrome://media-internals` is the
  per-stream decoder. `VaapiVideoDecoder` is hardware; `FFmpegVideoDecoder`/`Dav1dVideoDecoder`
  is software. **[verified]**
- Chromium media docs list software decoders (FFmpeg/Libvpx/Libaom) and hardware decoders
  (Vaapi/MediaCodec). `AcceleratedVideoDecodeLinux` is an experiment on Linux, not default-on
  like ChromeOS (`media/base/media_switches.cc`). **[verified]**
- Flatpak: GL is `org.freedesktop.Platform.GL`; VA-API extensions are runtime-provided; the
  sandbox needs `--device=dri`/`--device=all`, explicit filesystem access for sockets, and its
  `/tmp` is private. `--filesystem=/tmp` is too broad for DroidNux's session sockets.
  **[verified]**
- Flathub Chromium/Chrome manifests use `--device=all`, IPC, X11/Wayland sockets and bundled
  codecs. A custom GL/VA extension or scoped bind is the portable way to inject DroidNux
  drivers. **[verified]**
- YouTube offers `avc1`, `vp9` and `av01`; AV1 is preferred at higher resolutions. A VP9-only
  VA driver cannot hardware-decode AV1; forcing VP9 is a cheap mitigation, but H.264 hardware
  would still need the H.264 driver work. **[verified]**

## Mesa and Burrow

- Mesa docs: Turnip is Adreno Vulkan; Zink is Gallium over Vulkan; `ZINK_DESCRIPTORS`,
  `MESA_LOADER_DRIVER_OVERRIDE`, `TU_DEBUG` are the environment controls.
- `lfdevs/mesa-for-android-container` and `lfdevs/termux-va` are active Mesa/VA references
  (updated 2026-12-03).
- Burrow README: syscalls are emulated in-process with seccomp/SIGSYS; Chromium's sandbox needs
  PID namespaces or its set-UID helper; user namespaces are unavailable, so `--no-sandbox` is
  expected. Bind mounts are process bindings, not a security boundary.
- DroidNux README: Burrow plus the native Wayland compositor/KWin, Mesa (Turnip/Zink/GBM),
  Plasma. The hardware claim is correct for rendering; the codec claims in the old README were
  too broad.

## Source list

- DroidDeck: <https://github.com/Droid-Deck/DroidDeck>
  - `docs/development/x86-64-steam-client.md`
  - `app/src/main/java/com/droiddeck/launcher/runtime/LinuxRuntime.java`
- xdesx: <https://github.com/n2ray/xdesx>
  - `linux/chrome-zink/README.md`
  - `linux/packages/xdesk-core/usr/lib/xdesk/chrome-zink.sh`
  - `linux/chrome-zink/{dri3,glx,va}.cc`
  - `linux/vendor-wsi/README.md`
  - `linux/chrome-va/{build-chrome-va.sh,av1-limit.patch,av1-original-obu.patch,prime-vpp-wait.patch}`
- Termux:VA: <https://github.com/lfdevs/termux-va>
  - `README.md`, `doc/user-guide.md`, `doc/developer-guide.md`, `doc/compatibility.md`
- Chromium: <https://www.chromium.org/audio-video/>,
  <https://www.chromium.org/developers/design-documents/video/>,
  <https://peter.sh/experiments/chromium-command-line-switches/>
- Flatpak: <https://docs.flatpak.org/en/latest/extension.html>,
  <https://docs.flatpak.org/en/latest/sandbox-permissions.html>,
  <https://docs.flatpak.org/en/latest/under-the-hood.html>
- Flathub Chromium: <https://github.com/flathub/org.chromium.Chromium>
- Mesa: <https://docs.mesa3d.org/drivers/freedreno.html>,
  <https://docs.mesa3d.org/drivers/zink.html>, <https://docs.mesa3d.org/envvars.html>
- Burrow: <https://github.com/RickyTr99/burrow>
- DroidNux: <https://github.com/RickyTr99/droidnux>

Fetches that failed and are not sources: Chromium's `docs/linux/hardware_video.md` (404) and
the old `developers/design-documents/gpu/` page (404).
