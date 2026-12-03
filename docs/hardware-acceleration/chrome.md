# Chrome and Chromium

The libpci fix that made Chrome's GPU process survive, what is verified, and what Chrome's own
pages say. Claims are **[code]**, **[device]** or **[inferred]**.

## The crash and the fix

Chrome 158 Flatpak's GPU process exited with status 1 about 50 ms after start. After three
retries Chrome launched it with `--use-gl=disabled` and fell back to software. The cause was not
ANGLE, Zink or the Flatpak GL extension:

- `run-as app.droidnux.debug ls /sys/bus/pci/devices` → **Permission denied**.
- The Flatpak runtime ships `libpci.so.3`.
- Chromium's GPU process loads libpci; libpci exits the process when it cannot read a PCI device.
- DroidDeck documents the same failure on an Adreno 840 and fixes it by binding an empty folder
  over `/sys/bus/pci/devices`
  (`docs/development/x86-64-steam-client.md:128-132`, `LinuxRuntime.java:310-312,346-363`).

DroidNux now does the same in `Burrow.kt`: `pciDevicesUnreadable()` checks whether Android hides
the directory or a `vendor` file, and `guestCommand()` binds `files/empty-pci` over it. The test
is conditional, so readable PCI on other devices is unchanged. No Burrow C code changed; the
submodule is clean at `305b759`. **[code/device]**

## Verified result

On the OnePlus (Adreno 840), `chrome://gpu` after the fix:

```text
GPU process crash count: 0
Compositing: Hardware accelerated
OpenGL: Enabled
Rasterization: Hardware accelerated
WebGL: Hardware accelerated
WebGPU: Hardware accelerated
GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.3.1)
GL implementation parts: (gl=egl-angle,angle=opengl)
Ozone platform: wayland
```

No Chrome flags were needed; the default Flatpak launcher works. `droidnux-gpu-check chrome`
now detects a GPU process with `--use-gl=disabled` and labels it as a software fallback. **[device]**

## WebGL MSAA snow on Zink (fixed in Mesa 26.3.1)

Chrome's 4×AA WebGL canvas turned the `MeshNormalMaterial` torus on
<https://manthrax.github.io/mtx-gpuinfo/> into random RGB snow every few seconds. Firefox was
stable. The cause was Zink's emulation of `GL_EXT_multisampled_render_to_texture`: Mesa 26.2.5
created the transient for the whole mip chain and never invalidated it after transfer writes, so
stale samples were resolved. Hiding that extension removes the corruption, proving the path, but
loses the fast MSRTSS path.

Mesa 26.2.6 fixed the transient-validity part in two Zink-only commits: `2bf03ed979e` (create the
transient with only the attached level) and `f6ff9f2f5a4` (invalidate it after transfer writes).
The dn10 backport of those commits did not stop the visible snow on KGSL: the remaining race was a
separate Zink bug, `zink: emulated multisampled render to texture breaks the next draw`, fixed in
Mesa 26.3.0 and included in 26.3.1. A frame-diff detector that reads pixels stops the glitch while
it runs, so zero-event detector runs are false negatives; the test has to be visual.

26.3.1-dn1 was tested on the OnePlus with the Chrome extension at 26.3.1 and the old test switch
`DROIDNUX_CHROME_MSRTSS=0`. The `chrome://gpu` report says `GL_RENDERER: ANGLE (Mesa, zink Vulkan
1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.3.1)`, Max MSAA 4,
`GL_EXT_multisampled_render_to_texture` present, `disableMultisampledRenderToTexture` disabled, GPU
process crash count 0. The page held 4× MSAA at 52–54 FPS with no snow for several minutes, and two
windows of the same benchmark were clean. The Chrome-only override and its test switch are
therefore removed from `droidnux-bwrap`; no Chrome flags are used.

The `mesa-26.3.1-dn1` artifacts are published on the `bjornclauw/droidnux` fork and `Component.kt`
uses that release base for Mesa only; Plasma still comes from upstream. Fully quit and reopen
Chrome after the extension update: a new window in an already-running Chrome keeps the old
extension loaded.

If a future Mesa regresses this path, the measured fallback is
`MESA_EXTENSION_OVERRIDE=-GL_EXT_multisampled_render_to_texture` in a Chrome-only Flatpak
environment: ANGLE then uses the classic 4× resolve, 0 glitches, no FPS cost. Do not add a
detector: it hides the race. Neither change affects video decode; Chrome still uses VA-API and the
Flatpak VA/AHB work is separate. See [Video](video.md) and [Flatpak](flatpak.md).

## Reading Chrome correctly

- `chrome://gpu` → Graphics Feature Status, Driver Information, `GL_RENDERER`, GPU process crash
  count. It is the page/renderer view.
- `chrome://media-internals` → active player → `kVideoDecoderName`. `VaapiVideoDecoder` is
  hardware; `FFmpegVideoDecoder`/`Dav1dVideoDecoder` is software.
- *Video Decode: Hardware accelerated* in `chrome://gpu` is a feature status, not proof for the
  current stream.
- YouTube commonly serves AV1; the current VA-API driver is VP9-only and Flatpak has no VA driver,
  so YouTube video remains software. See [Video](video.md) and [Flatpak](flatpak.md).

## Reference paths that are not the fix

xdesx's Chrome launcher uses X11 and a private Mesa/DRI3/VA stack:

```sh
--no-sandbox --ozone-platform=x11 --use-gl=angle --use-angle=gl --ignore-gpu-blocklist
--disable-features=Vulkan,...
--enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL,...
--hardware-video-device-path=/dev/kgsl-3d0
```

plus `MESA_LOADER_DRIVER_OVERRIDE=zink`, `ZINK_DESCRIPTORS=lazy`, `TU_DEBUG=sysmem`,
`libxdesk-dri3.so`, a GLX wrapper and a `RTLD_LOCAL` VA entry library. Its 2026-11-23 test still
reports 33-34% dropped frames under a heavy WebGL+video load. This is a reference for future
video work, not a prerequisite for Chrome's renderer: the libpci bind and the default Wayland
ANGLE path are enough on DroidNux. **[device/research]**

Measured while probing the Chrome path: a minimal `eglChooseConfig` for RGB8 selected a 10-bit
visual (`0x30335258`) and `eglCreateWindowSurface` returned `EGL_BAD_MATCH`; RGB8 with alpha 8
selected ARGB8888 (`0x34325241`) and the window surface worked. Keep this in mind if a future
Chrome/ANGLE change starts creating window surfaces, but it was not the libpci crash.

## Firefox

Firefox is the working browser today: WebRender on Zink/Turnip, video decode software by
preference. See [Video](video.md).
