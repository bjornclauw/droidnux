# Checking whether an app uses the GPU

Run the check in the desktop's Konsole, after the app has started:

```sh
droidnux-gpu-check                 # the desktop's renderer, and every process using the GPU now
droidnux-gpu-check firefox-esr     # one app, by process name, command or PID
```

The app is installed in the desktop, not on Android, so the check runs inside the guest.

## What the output means

- `EGL: zink Vulkan 1.4(Adreno … (MESA_TURNIP))` — DroidNux's Mesa is active and the desktop's
  OpenGL goes through Zink to Turnip. If it says `skipped`, the command was run outside the
  desktop's environment (for example with `sudo`) or the desktop is not running.
- `Turnip/Zink` under a process — the process loaded the freedreno Vulkan driver. Zink sends every
  OpenGL app through it, so this is the GPU path for both OpenGL and Vulkan.
- `software …` — a software renderer (`llvmpipe`, `SwiftShader`, …) was loaded instead. The app is
  on the CPU.
- `VA-API driver` — the app loaded DroidNux's hardware video decode driver. This is separate from
  its drawing path: a browser can draw on the GPU and still decode video on the CPU.
- `no GPU driver` — the app used no GL/Vulkan API at all. Simple 2D apps are normal here: KWin
  still composites their window on the GPU. Browsers and 3D apps should load the driver.
- `GPU disabled (software fallback)` — a Chromium-based app has given up after its GPU process
  crashed (`--use-gl=disabled`). Check `chrome://gpu` and the session log.

A browser reports its own state more precisely than `/proc` can:

- **Chromium, Chrome, Brave, Vivaldi, Edge**: open `chrome://gpu`. *Compositing* and *WebGL* should
  say *Hardware accelerated*, and `GL_RENDERER` should name `zink`. *Software only* or
  *SwiftShader* means hardware acceleration is off.
- **Firefox**: open `about:support` → *Graphics*. *Compositing* should be `WebRender`, not
  `WebRender (Software)`; the WebGL renderer should name Zink/the Adreno.
- **Electron apps**: the process check is the practical test; they do not expose `chrome://gpu`.

## Video decode

`vainfo` lists exactly what the DroidNux VA-API driver advertises; install it once with
`sudo apt install libva-utils`. Today the driver advertises VP9 only, so H.264, HEVC and AV1 stay
on the CPU in mpv and ffmpeg. Firefox keeps software video decode deliberately
(`firefox-prefs.js`).

For a player, `mpv --hwdec=vaapi --msg-level=vd=v file` logs `Using hardware decoding (vaapi)` when
it uses the driver. Flatpak players do not get the VA-API driver today; see below. Chrome's
`chrome://gpu` *Video Decode: Hardware accelerated* is the feature status, not the current
stream: `chrome://media-internals` names the actual decoder (`VaapiVideoDecoder` is hardware,
`Dav1dVideoDecoder`/`FFmpegVideoDecoder` is software). YouTube commonly serves AV1 (`av01…`), which
the current VA-API driver does not offer, so that video stays on the CPU even with Chrome's GPU
compositing enabled.

## Optional standard tools

The checker needs no extra packages. `mesa-utils`, `libva-utils` and `vulkan-tools` add the usual
one-line probes:

```sh
sudo apt install mesa-utils libva-utils vulkan-tools
glxinfo -B        # OpenGL renderer in the session
vainfo            # VA-API profiles
vulkaninfo --summary
```

## Flatpak

A Flatpak app only gets DroidNux's Mesa when its runtime has the `org.freedesktop.Platform.GL.droidnux`
extension. `droidnux-flatpak-gl` installs it for the branches the app was built for; without it the
app renders in software. `droidnux-gpu-check` shows that as a process with `no GPU driver` (or the
runtime's software renderer). The extension has no VA-API driver, because its socket is in the
session's `/tmp`, which the Flatpak sandbox does not share; Flatpak video decode is software.

## Chromium's GPU process and `/sys/bus/pci/devices`

Chromium's GPU process loads `libpci`. Android denies apps access to `/sys/bus/pci/devices`, and
libpci exits the process on that error; Chrome then retries and, after a few crashes, switches to
software. Burrow hides an unreadable `/sys/bus/pci/devices` behind an empty folder
(`Burrow.kt`, `pciDevicesUnreadable`), so the GPU process can start. This was confirmed on the
OnePlus (Adreno 840): before the bind, every GPU process exited with status 1 in about 50 ms and
`chrome://gpu` was all software; afterwards it reports `ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840
(MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.3.1)` with compositing, WebGL and WebGPU hardware accelerated.

## Limits

The process check shows which driver an app loaded, not how many frames it sent through it. A
browser's GPU process can load Turnip and still choose software compositing, which is why
`chrome://gpu` and `about:support` win for browsers. Conversely, an app that uses no GL/Vulkan is
not a bug if it is a simple 2D app.

The compositor's `DroidNux.WL` log (`adb logcat -s DroidNux.WL`) reports whether buffers reached
Android without a CPU copy. That is KWin's output path, not an individual app's rendering path:
KWin is the only Wayland client of DroidNux's compositor.
