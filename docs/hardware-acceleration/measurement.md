# Measurement checklist

Measure before changing drivers, VA-API or compositor code. Keep the same display size,
refresh rate, browser build and session for comparisons. Claims below are **[code]** or
**[device]** unless marked otherwise.

## Tools that exist

| Tool | Covers | Missing |
|---|---|---|
| `droidnux-gpu-check` | EGL offscreen renderer, per-process Turnip/render-node/software signals, Chrome `--use-gl=disabled`, KWin support information, `vainfo` profiles | FPS, pacing, power, active decoder, per-client copy path |
| `docs/gpu-check.md` | How to use it, browser pages, Flatpak limits, libpci note | — |
| Desktop stats overlay | Presenter FPS and frame ms/max, memory, battery | GPU % is expected empty on Android 16: SELinux denies KGSL sysfs to the app; whole-pipeline timing; no per-app or decode |
| `dumpsys gpu --gpuwork` (adb shell) | Per-PID GPU memory; per-UID GPU active/inactive time (eBPF) | Shell/`DUMP`-gated; `run-as` fails; per-UID is session-wide, map is periodically cleared; no per-app load |
| `DroidNux.WL` logs | `app buffer, no copies` vs `copied by the CPU`, fence presence | Needs `adb logcat`; no UI |
| `chrome://gpu` / `chrome://media-internals` | Renderer/compositing state; per-stream decoder | Not a performance trace |
| `vainfo`, `glxinfo`, `vulkaninfo` | Profiles and renderer strings | Not installed by default |

The stats overlay's `frameMs` is damage-copy + submit, not the whole pipeline
(`DesktopActivity.kt:1056`). Do not use it as an end-to-end frame time.

## P0 checklist

Run inside the desktop's Konsole unless noted. Record the output in this document or a linked
log; do not summarize from memory.

1. **Session gate and renderer**

   ```sh
   echo "$MESA_LOADER_DRIVER_OVERRIDE $GALLIUM_DRIVER $__GLX_VENDOR_LIBRARY_NAME"
   ls -l /dev/kgsl-3d0 /dev/dri
   droidnux-gpu-check
   qdbus6 org.kde.KWin /KWin supportInformation
   ```

   Expect `zink`/`Turnip`, `KWin: OpenGL`, and a real `zink Vulkan…` renderer. A software
   session says so in the session log (`GPU: software rendering`).

2. **Chrome page rendering**

   Open `chrome://gpu` and record:
   - Graphics Feature Status (Compositing, OpenGL, WebGL, WebGPU)
   - `GL_RENDERER`
   - GPU process crash count
   - Ozone platform and command line

   The verified target is `ANGLE (Mesa, zink Vulkan 1.4(Adreno … (MESA_TURNIP)), …)` with crash
   count 0. If the GPU process says `--use-gl=disabled`, stop and investigate libpci/session.

3. **Chrome video decode**

   Play YouTube AV1 and a VP9 clip, then open `chrome://media-internals` for the active player.
   Record:
   - `kVideoDecoderName` (`VaapiVideoDecoder` = hardware; `Dav1dVideoDecoder`/`FFmpegVideoDecoder`
     = software)
   - dropped frames from `getVideoPlaybackQuality()` or the Stats for nerds panel
   - CPU while playing

   `chrome://gpu`'s *Video Decode: Hardware accelerated* alone is not evidence. AV1 is expected
   to be software with the current VP9-only driver.

4. **VA-API and players**

   ```sh
   sudo apt install -y libva-utils mpv
   vainfo
   mpv --hwdec=vaapi --msg-level=vd=v <vp9.webm>
   mpv --hwdec=vaapi --msg-level=vd=v <h264.mp4>
   ```

   Record the profiles that `vainfo` actually lists, and whether mpv logs
   `Using hardware decoding (vaapi)`. VP9 is the only profile expected today; H.264 should be
   software.

5. **Flatpak sandbox**

   Inside a Flatpak shell, check what is visible:

   ```sh
   flatpak run --command=sh com.google.Chrome -c \
     'id; echo "$DROIDNUX_AHB_SOCKET"; ls -l /tmp/.droidnux-* /dev/kgsl-3d0 2>&1; command -v vainfo'
   ```

   Record whether the AHB/VA socket and `/dev/kgsl-3d0` are visible, and whether the runtime has
   the DroidNux GL extension. Do not add `--filesystem=/tmp` just to make this pass.

6. **Copy path per client**

   ```sh
   adb logcat -s DroidNux.WL
   ```

   For each client (KWin, Xwayland, Firefox, Chrome), record `app buffer, no copies` versus
   `copied by the CPU`. Match the size/format to the client; do not assume every wl_shm surface
   is a problem.

7. **FPS and frame pacing**

   Use a fixed 1920x1080 virtual display and the same desktop scale, then run `glmark2` or
   `vkcube` and the stats overlay:

   ```sh
   glmark2 --fullscreen --size 1920x1080
   vkcube --present_mode fifo
   ```

   Record FPS vs refresh, avg/max frame time, per-UID GPU work from `adb shell dumpsys gpu`
   (session-wide; the stats overlay's GPU tile is empty on Android 16), and power/thermal state.
   Per-app GPU load is not available. The existing research notes say this has not been measured
   fairly yet (`research/burrow-vs-droiddeck.md:226-235`).

## Definition of a win

Do not claim “hardware acceleration is faster” from driver selection alone. A result should name:

- the exact app, codec, resolution, display mode and session;
- the renderer/decoder actually used;
- FPS and dropped frames, CPU time, per-UID GPU work (`dumpsys gpu`) and power where possible;
  per-app GPU time is unavailable on this KGSL stack;
- the before/after condition on the same device.

For YouTube, “hardware” means `chrome://media-internals` names a hardware decoder, not a green
status in `chrome://gpu`.

## Proposed phone-screen debug overlay

The user asked for a phone-side option while a Linux app is maximized, instead of running
`droidnux-gpu-check` in a Konsole. The feasibility work is in [Debug overlay](debug-overlay.md):
active KWin window/pid, per-process Turnip/render-node/software state and session-global FPS/GPU
data are retrievable; per-app FPS, GPU time, decoder state and copy path are not. The overlay
should reuse these measurements, not replace them.
