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
GL_RENDERER: ANGLE (Mesa, zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)), OpenGL ES 3.2 Mesa 26.2.5)
GL implementation parts: (gl=egl-angle,angle=opengl)
Ozone platform: wayland
```

No Chrome flags were needed; the default Flatpak launcher works. `droidnux-gpu-check chrome`
now detects a GPU process with `--use-gl=disabled` and labels it as a software fallback. **[device]**

## WebGL MSAA snow on Zink (fix backported for dn10)

Chrome's 4×AA WebGL canvas turned the `MeshNormalMaterial` torus on
<https://manthrax.github.io/mtx-gpuinfo/> into random RGB snow every few seconds. Firefox was
stable. The cause was Zink's emulation of `GL_EXT_multisampled_render_to_texture`: Mesa 26.2.5
created the transient for the whole mip chain and never invalidated it after transfer writes, so
stale samples were resolved. Hiding that extension removes the corruption, proving the path, but
loses the fast MSRTSS path.

Mesa 26.2.6 fixes the transient-validity part in two Zink-only commits: `2bf03ed979e` (create the
transient with only the attached level) and `f6ff9f2f5a4` (invalidate it after transfer writes),
listed in the [Mesa 26.2.6 release notes](https://docs.mesa3d.org/relnotes/26.2.6.html). Both are
backported as `guest/mesa/patches/0010-*` and `0011-*`; the component revision is `dn10`. On this
KGSL/Zink stack the backport alone still shows the visible snow. A frame-diff detector that reads
pixels stops the glitch while it runs, so zero-event detector runs are false negatives.

The reliable fix is Chrome-only and lives in DroidNux: `droidnux-bwrap` sets
`MESA_EXTENSION_OVERRIDE=-GL_EXT_multisampled_render_to_texture` when
`FLATPAK_ID=com.google.Chrome` and the DroidNux GL extension is active. ANGLE falls back to the
classic 4× resolve; `samples` stays 4, the snow is gone, and FPS is unchanged at 50–55. Control
test: with the override the page is clean; without it the glitch returns. The normal Chrome
profile launched through the patched `droidnux-bwrap` was then confirmed clean, not only the test
profile. The backport is kept (it fixes the underlying transient validity for other cases), but
the override is the shipped workaround until Zink/Turnip handles this MSRTSS path correctly.

The `mesa-26.2.5-dn10` artifacts are published on the `bjornclauw/droidnux` fork and `Component.kt`
uses that release base for Mesa only; Plasma still comes from upstream. Fully quit and reopen
Chrome after the extension update: a new window in an already-running Chrome keeps the old
extension loaded.

## Removing the override

The first real candidate is already visible in Mesa's release notes: **26.3.0** lists
`zink: emulated multisampled render to texture breaks the next draw` under bug fixes, and
26.3.1 includes that release. Test a 26.3.x build; do not remove the override from a release note
alone. Mesa 26.2.6 looked like the fix too, but did not cover the visual race.

`droidnux-bwrap` has a test switch:

```sh
flatpak override --user --env=DROIDNUX_CHROME_MSRTSS=0 com.google.Chrome
# fully quit Chrome, reopen the page, watch it without a pixel readback
flatpak override --user --unset-env=DROIDNUX_CHROME_MSRTSS com.google.Chrome
```

A candidate passes only when, with the override off and no detector, the page holds 4× MSAA
without visible snow for several minutes, a second WebGL page is clean, FPS does not regress, and
the desktop/other apps are unaffected. Then remove the override from `droidnux-bwrap`, and remove
the 26.2.6 backport patches if 26.3.x already contains them. Re-check Mesa release notes/commits
for `msrtss`, `multisampled`, `transient`, `resolve` and `zink`; also watch Chromium/ANGLE changes
that might stop using the path.

If the backport has to be disabled, `MESA_EXTENSION_OVERRIDE=-GL_EXT_multisampled_render_to_texture`
in a Chrome-only Flatpak environment is the measured fallback (0 glitches, 4× AA retained, no FPS
cost). Neither change affects video decode; Chrome still uses VA-API and the Flatpak VA/AHB work is
separate. See [Video](video.md) and [Flatpak](flatpak.md).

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
