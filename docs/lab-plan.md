# DroidNux Lab — Experimental Development Plan

Project purpose: Develop DroidNux towards a more complete, performant and hardware-accelerated Linux desktop environment on Android, while preserving the existing Burrow-based architecture.

Baseline: "bjornclauw/droidnux", branch "experiment/droidnux-lab" at `22bfd14`
(latest Mesa `26.3.1-dn1`; parent "experiment/mesa-26.3.1" at `26918e5`)

Experimental workspace: the existing "experiment/droidnux-lab" branch in the
fork. No separate repository for now; the separate-repo proposal in §2.1 is
deferred.

Upstream projects:

- DroidNux: "RickyTr99/droidnux"
- Burrow: "RickyTr99/burrow"

Status: Proposed plan — baseline pinned, implementation has not started.

Current decisions (2026-12-06):

- Use the existing `experiment/droidnux-lab` branch; do not create a separate
  `droidnux-lab` repository for now.
- Baseline is `22bfd14` (latest Mesa `26.3.1-dn1`); `experiment/mesa-26.3.1`
  is `26918e5`, one docs commit behind.
- Work incrementally and fix issues as they are encountered, with measurements
  and rollback notes.
- First target is the current ~45 fps / dropped-frame present regression, not
  new GPU abstraction or providers.
- Workstream C's Chrome MSRTSS removal is already done at `26918e5`; treat it
  as a visual regression guard rather than future work.

---

## 1. Vision and engineering principles

The objective is to make DroidNux behave as closely as reasonably possible to a native Linux desktop, while accepting that Android remains the host operating system and imposes real kernel, permission, device and security restrictions.

Burrow is the foundation of the Linux environment. It is not to be replaced by PRoot, another userspace runtime or an alternative container architecture.

The project will follow these principles:

1. Preserve Burrow as the runtime foundation. Improve Linux compatibility around it and only extend Burrow itself when a measured application requirement demonstrates a genuine runtime limitation.
2. Prefer native hardware paths. Avoid unnecessary CPU copies, software rendering and software video decoding.
3. Measure before optimising. Every performance improvement must have reproducible before-and-after measurements.
4. Separate hardware from policy. GPU discovery, device exposure, driver selection and application-specific workarounds must not be unnecessarily coupled.
5. Keep upstream compatibility. Track and pin upstream Burrow revisions. Avoid maintaining a private Burrow fork unless a necessary fix cannot be contributed upstream.
6. Be explicit about Android limitations. Never present emulated Linux functionality as a real kernel feature or claim that Flatpak provides security isolation when the required kernel mechanisms are unavailable.
7. Build incrementally. Each improvement must be independently testable and reversible.

## 2. Experimental repository and source control

### 2.1 Experimental workspace

Use the existing `experiment/droidnux-lab` branch in `bjornclauw/droidnux`. Do
not create a separate repository for now: the branch already contains the
complete DroidNux tree, the Mesa 26.3.1 work and patches, the Burrow submodule,
the hardware acceleration documentation and measurements, the external-monitor
and display work, and the build/CI configuration. It is based on the latest Mesa
branch (`feature/gpu-acceleration` at `22bfd14`, tag `mesa-26.3.1-dn1`) and is
one docs commit ahead of `experiment/mesa-26.3.1` (`26918e5`).

The existing repository remains the reference; experimental work lives on the
lab branch and on workstream branches cut from it. A separate `droidnux-lab`
repository is deferred until the branch model proves insufficient.

### 2.2 Branch strategy

Branch | Purpose
--- | ---
"main" | Known-good experimental baseline
"experiment/gpu-architecture" | GPU abstraction and hardware discovery
"experiment/display-pipeline" | External display and buffer optimisation
"experiment/linux-compat" | Linux userspace and Burrow compatibility
"experiment/flatpak" | Flatpak, portals and application compatibility
"experiment/video-acceleration" | VA-API and MediaCodec integration
"experiment/debug-tools" | Diagnostics and phone-side debug overlay
"integration/next" | Tested combination of completed experimental features

Every feature branch starts from the same documented baseline or from a reviewed integration commit.

Start with the lab branch and create workstream branches only when work actually
starts; keep at most two or three active and merge through `integration/next`.
`main` remains the upstream mirror in this repository, not the lab baseline.

Do not combine unrelated changes merely to reduce the number of branches.

### 2.3 Baseline identification

Before implementation:

- Record the exact source commit of "experiment/mesa-26.3.1".
- Record every Git submodule commit, especially Burrow.
- Confirm that all required submodules are populated.
- Record the Mesa version, patch series and build configuration.
- Record the current Android device, kernel, GPU and Android version used for testing.
- Run the existing build and test procedures.
- Save the baseline APK and component checksums.

No implementation should begin until the baseline is reproducible. The current
baseline is recorded in [Lab baseline](lab-baseline.md).

## 3. Workstream A — GPU architecture and hardware support

Priority: P1

### Objective

Remove the assumption that every supported Android device must expose Qualcomm KGSL in exactly the same way.

The existing "Burrow.kt" implementation directly handles "/dev/kgsl-3d0", creates synthetic sysfs information and exposes the device through a DRM-compatible render-node path.

This works for the current Adreno/Turnip architecture, but it is not a general GPU abstraction.

### Planned architecture

Introduce a GPU provider interface between Android hardware discovery and guest device exposure.

Initial providers:

#### A. KGSL provider

- Preserve the existing Adreno implementation.
- Keep current device-node binding behaviour.
- Preserve the synthetic sysfs entries required by Mesa.
- Avoid regressions on existing Adreno devices.

#### B. DRM render-node provider

- Detect a genuine accessible DRM render node.
- Read its actual device identity and sysfs information.
- Expose the real node instead of manufacturing a KGSL compatibility node.
- Validate the Mesa driver and buffer import path independently.

#### C. Future providers

- Investigate Mali/Panfrost.
- Investigate PowerVR and other Android GPU implementations.
- Only implement a provider when a concrete device, accessible driver interface and test environment are available.

Do not assume that a GPU being present in Android means that Linux userspace can access it.

### Acceptance criteria

- Existing Adreno devices retain their current rendering behaviour.
- GPU discovery works independently of the selected provider.
- Unsupported GPUs fail gracefully into software rendering.
- The guest receives only device interfaces that actually exist or are deliberately emulated.
- Provider selection and failure reasons are visible in diagnostics.

## 4. Workstream B — External display and rendering pipeline

Priority: P1

### Objective

Improve external-monitor image quality, frame pacing and rendering efficiency.

Current blocker (2026-12-04): ~45 fps / ~24% dropped frames at 720p60 and
1440p60, with both VA-API and normal software-decoding Firefox, persisting
across Mesa rollback and branch tests. Triage this before buffer/format work;
the stats overlay's `frameMs` covers copy+submit only, not end-to-end present
latency.

The current compositor can present certain application buffers without copying, but the zero-copy path has restrictions:

- Single-plane buffers.
- Linear layout.
- ARGB8888/XRGB8888 formats.
- Offset zero.
- Buffers allocated through the application's allocator.

Other formats, modifiers, foreign dma-bufs and shared-memory buffers may fall back to CPU copying.

### Planned improvements

1. Instrument every buffer import and presentation path.
2. Identify which applications and formats cause CPU copies.
3. Improve dma-buf import compatibility where the Android GPU and compositor support it.
4. Investigate additional formats and modifiers without advertising unsupported combinations.
5. Review buffer lifetime, acquire fences and release synchronisation.
6. Investigate frame pacing and presentation latency.
7. Review scaling, colour handling, output refresh rates and external-display resolution.
8. Investigate whether additional presentation paths can reduce copies without compromising stability.

### Measurement requirements

Record:

- Resolution and refresh rate.
- Actual renderer.
- Buffer format and modifier.
- Number of CPU copies.
- Average and maximum frame time.
- Dropped frames.
- GPU and CPU workload.
- Power consumption and thermal state where possible.

Use the same device, display mode and workload for before-and-after comparisons.

Do not claim zero-copy or improved performance solely because the GPU driver is active.

## 5. Workstream C — Mesa, Turnip and Zink

Priority: P1

### Objective

Build on the Mesa 26.3.1 experimental work and establish a reproducible graphics stack.

Current architecture:

- Turnip for Adreno Vulkan.
- Zink for OpenGL through Vulkan.
- GBM/EGL for the nested Wayland desktop.
- A separate DroidNux Mesa installation.
- A separate Flatpak GL extension.

### Planned improvements

1. Reproduce the Mesa 26.3.1 build.
2. Review every DroidNux Mesa patch and document why it exists.
3. Re-run the Chrome 4×MSAA visual test on every Mesa bump; the MSRTSS override was already removed at `26918e5` after a clean test, and pixel-readback detectors are false negatives.
4. Keep `MESA_EXTENSION_OVERRIDE=-GL_EXT_multisampled_render_to_texture` documented as the measured fallback, not as an active override.
5. Investigate the current ~45 fps / dropped-frame present regression before adding new graphics features.
6. Benchmark KWin, Plasma, Firefox, Chrome and representative desktop applications.
7. Review Mesa runtime extension compatibility.
8. Avoid silently falling back to software rendering when a Flatpak runtime lacks the required GL extension.
9. Keep Mesa and Plasma component versions independently managed.

### Acceptance criteria

- Reproducible Mesa builds with recorded checksums.
- No visual corruption in the tested WebGL/MSAA workloads.
- Stable Vulkan and OpenGL rendering.
- Known-good software fallback.
- Clear diagnostics when a runtime does not have the DroidNux GL extension.

## 6. Workstream D — Linux compatibility and Burrow integration

Priority: P1

### Objective

Make Linux applications behave more like they are running on a conventional Linux system.

Burrow already emulates selected Linux behaviour through seccomp/SIGSYS handling, path translation, process execution, identity emulation, sockets, IPC and mount-related operations.

The objective is not to recreate a Linux kernel. It is to close the practical compatibility gaps that prevent real Linux applications from working correctly.

### Compatibility test matrix

Prioritise real workloads:

Workload | Compatibility areas
--- | ---
KDE Plasma/KWin | Processes, signals, sockets, shared memory, filesystem
Firefox/Chromium | Process execution, "/proc", seccomp interaction, sockets
Flatpak | bwrap operations, mounts, portals, "/proc", device access
Electron applications | Process trees, shared memory, sandbox fallback
Development tools | Debugging, process inspection, filesystem semantics
Games and graphics tools | GPU access, shared memory, device interfaces
System utilities | IDs, permissions, mount information, network interfaces

For each failure, identify its actual source:

- Burrow runtime limitation.
- Android kernel limitation.
- SELinux or Android permission restriction.
- Missing guest userspace service.
- Incorrect or incomplete synthetic filesystem information.
- Application-specific incompatibility.

### Planned improvements

1. Populate and inspect the exact pinned Burrow source.
2. Run the upstream Burrow test suite.
3. Add DroidNux-specific compatibility tests.
4. Use Burrow syscall statistics to identify frequently used and expensive compatibility paths.
5. Prioritise missing behaviour based on actual application failures.
6. Improve "/proc", "/sys", cgroup and device visibility where it is safe and meaningful.
7. Improve process lifecycle, signal handling and system-service integration.
8. Preserve compatibility with upstream root filesystems and normal Debian packages.

### Burrow maintenance policy

- Keep the submodule pinned to a documented upstream commit.
- Review upstream improvements before implementing local alternatives.
- Submit generally useful fixes upstream where possible.
- Keep DroidNux-specific policy in the Android application layer.
- Never claim real namespace or security isolation when only userspace emulation is provided.

## 7. Workstream E — Flatpak, portals and application compatibility

Priority: P1

### Objective

Make Flatpak applications work reliably within the limits of Android.

The current bwrap replacement builds a best-effort filesystem view using Burrow. It is not a security sandbox.

The experimental branch already includes handling to skip the inaccessible "/dev/udmabuf" bind rather than aborting the launch. This needs repeatable application testing.

### Planned improvements

1. Audit the current document portal implementation.
2. Integrate and validate the no-FUSE "org.freedesktop.portal.Documents" approach if it is still missing.
3. Verify "/proc/<pid>/root" behaviour and Flatpak ".flatpak-info" handling.
4. Verify recursive bind behaviour and the synthetic sysfs information required by Flatpak GPU discovery.
5. Test inaccessible device handling, especially "/dev/udmabuf".
6. Improve diagnostics for unsupported bwrap options.
7. Keep filesystem exposure as narrow as practical.
8. Ensure applications receive the correct GL extension for their runtime branch.
9. Avoid exposing the entire session "/tmp" directory to Flatpak applications.

### Test applications

- Krita.
- Inkscape.
- Google Chrome.
- Telegram or another Electron application.
- A GTK application.
- A KDE application.

Test:

- Launch and exit.
- GPU rendering.
- File chooser and document portal.
- Open/save.
- Drag and drop.
- Shared storage.
- USB storage.
- Audio and input.

Document unsupported Flatpak features explicitly.

## 8. Workstream F — Hardware video decoding

Priority: P2

### Objective

Separate hardware video decoding from graphics rendering and progressively extend codec support.

The current DroidNux VA-API driver advertises VP9 Profile 0 with VLD. The Android application already has an H.264 MediaCodec path, but the guest VA-API driver does not currently expose the complete H.264 path.

Flatpak currently lacks the VA driver and access to the relevant video sockets.

Current state: the VP9 VA-API path decodes at ~0.37 ms/frame, but the Firefox
VA-API test is paused; Firefox ESR statically blocks `DMABUF_SURFACE_EXPORT` for
Mesa, and the normal Firefox profile remains software. Treat this as the starting
point, not a green field.

### Planned order

#### Phase 1 — VP9

- Verify native guest VA-API.
- Test "vainfo".
- Test mpv hardware decoding.
- Verify actual decoder selection in browsers.

#### Phase 2 — H.264

- Design the SPS/PPS initialisation-data transport.
- Decide between a new protocol message and driver-side buffering/prepending.
- Implement the VA-API profile and VLD path.
- Verify MediaCodec format initialisation.

#### Phase 3 — Flatpak VA-API

- Build and package the VA driver for supported Flatpak runtimes.
- Expose only the required video and AHardwareBuffer sockets.
- Define ownership, permissions and cleanup.
- Test actual decoder use inside the sandbox.

#### Phase 4 — AV1 and HEVC

- Investigate Android MediaCodec support per device.
- Add protocol support where justified.
- Investigate efficient buffer sharing and import.
- Test 10-bit and chroma-format limitations.

### Acceptance criteria

A hardware-decoding claim requires proof from the active stream, such as "VaapiVideoDecoder", together with dropped-frame and CPU measurements.

A browser's generic hardware-video status is not sufficient proof.

## 9. Workstream G — Android/Linux integration and desktop completeness

Priority: P2

### Objective

Make the Linux environment feel less like an application running inside Android and more like a coherent desktop system.

Review and improve the integration of:

- Process lifecycle and session management.
- Systemd-less service compatibility.
- logind and session state.
- Journald and logging.
- Network configuration and DNS.
- Audio through PipeWire.
- Clipboard sharing.
- Shared storage and USB drives.
- Display orientation and brightness.
- Battery and power information.
- Input devices, keyboard, mouse and trackpad.
- Cgroup and process information.
- Time zone, locale and hostname presentation.

The goal is consistent Linux behaviour, not the creation of fake kernel functionality that applications may rely on incorrectly.

## 10. Workstream H — Diagnostics and phone-side debug overlay

Priority: P2

### Objective

Make GPU and application diagnostics accessible from the Android phone while the Linux desktop is running on an external monitor.

### Planned implementation

#### Guest side

- KWin script reports the active window.
- A small status service receives the information.
- The service writes an atomic status file containing PID, caption, app ID, geometry and timestamp.

#### Android side

- Read the status file only while the debug option is enabled.
- Inspect the active application's process family.
- Reuse the existing "droidnux-gpu-check" detection logic.
- Display renderer, software fallback and Chrome GPU-process state.
- Display session FPS and frame-time information.
- Display GPU-process CPU time as a clearly labelled proxy.

### Important limitations

- KGSL does not provide the required per-process GPU-time information through the current accessible interfaces.
- Android 16 SELinux prevents the app from reading the relevant KGSL sysfs counters on the tested device.
- Per-UID GPU work requires a privileged source such as Shizuku, root or an ADB sidecar.
- Per-app decoder state and per-app FPS are not directly available through the existing interfaces.

Never display inferred values as measured GPU utilisation.

The overlay must be read-only, optional and disabled by default.

## 11. Testing, CI and release discipline

Every feature must pass a defined validation process.

### Build validation

- Android debug build.
- Android release build.
- Native C/C++ compilation.
- Mesa component build.
- Flatpak GL extension build.
- Burrow upstream tests.
- Kotlin unit tests.
- Lint and static analysis.

### Device validation

Maintain a device test matrix with:

- Android version.
- Kernel version.
- SoC.
- GPU.
- GPU driver interface.
- External display type.
- Supported resolutions and refresh rates.
- SELinux restrictions.
- Known limitations.

The current Adreno test device remains the reference device, but additional devices must be introduced before claiming broader GPU compatibility.

### Change acceptance

Every feature requires:

1. A clear problem statement.
2. A documented implementation.
3. A reproducible test.
4. Before-and-after evidence.
5. A rollback path.
6. An explicit list of remaining limitations.

No feature is considered complete merely because it compiles.

## 12. Implementation phases

Phase | Main objective | Deliverable
--- | --- | ---
0 | Establish isolated experimental repository and baseline | Reproducible source baseline
1 | Audit architecture and hardware discovery | GPU provider design and compatibility inventory
2 | Improve GPU abstraction | KGSL provider plus tested DRM discovery path
3 | Improve display pipeline | Buffer/copy analysis and measured presentation improvements
4 | Stabilise Mesa 26.3.1 | Reproducible Mesa build and validated rendering
5 | Improve Linux compatibility | Workload-based Burrow compatibility suite
6 | Improve Flatpak | Working portals, GL extension and application test matrix
7 | Extend video acceleration | VP9 validation, H.264 implementation and Flatpak VA
8 | Improve Android integration | More complete Linux desktop services
9 | Add diagnostics | Phone-side debug overlay and reliable measurements
10 | Integration and release candidate | Tested experimental desktop build

Phases may overlap where there are no shared implementation dependencies, but each workstream should remain independently reviewable.

## 13. Definition of success

DroidNux Lab will be successful when:

- Burrow remains the stable foundation of the Linux environment.
- Existing Adreno hardware acceleration remains reliable.
- GPU support is architecturally ready for additional hardware providers.
- External displays render with fewer unnecessary copies and consistent frame pacing.
- Mesa builds are reproducible and graphics regressions are measurable.
- Linux applications behave consistently across the supported compatibility matrix.
- Flatpak applications have working portals and the best possible GPU integration within Android's restrictions.
- Hardware video decoding is verified per codec and per application.
- Android integration feels coherent rather than like a collection of workarounds.
- Diagnostics clearly distinguish measured facts from estimates and unavailable metrics.

The final objective is not to pretend Android is a Linux kernel. It is to build the most capable, efficient and compatible Linux desktop environment that can realistically run on top of Android without root.
