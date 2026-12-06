# DroidNux Lab

Goal: a more complete, hardware-accelerated Linux desktop on Android. Burrow remains the runtime.

## Rules

- Burrow first; extend it only for a measured blocker.
- Hardware paths over copies and software fallbacks.
- Measure before and after; change one variable at a time.
- Keep hardware discovery separate from policy.
- Track upstream; contribute fixes upstream.
- State Android limits; Flatpak's bwrap is not a security sandbox.
- Every change is testable and reversible.

## Patches

- Default is no fork. Burrow stays pinned upstream; Plasma and Mesa are patched downstream packages.
- Burrow: put DroidNux policy in `Burrow.kt` (device binds, environment, synthetic sysfs, flags), not a fork. Examples: the KGSL→DRM node bind and the PCI bind. If a runtime-internal patch is unavoidable: fork/branch `droidnux/<topic>`, pin the submodule commit, record symptom and reproducer, why `Burrow.kt`/guest cannot fix it, upstream issue/PR, drop condition and before/after. Upstream it; drop the patch when merged.
- Plasma source patches: `guest/plasma/patches/<package>`, Debian source versions in `guest/plasma/version.sh`. Each patch carries `Upstream:` or `not-upstreamable: <reason>`, `Drop when:`, `Fallback if dropped:`. File generic fixes upstream first; no Plasma/KWin/Qt fork.
- Plasma runtime shims: `guest/kwin-pacing`; gate on supported KWin/Qt versions, provide an opt-out env, fail silent-off on mismatch, and attach same-device before/after or mark experimental.
- Mesa: `guest/mesa/patches`, versions in `guest/mesa/version.sh`; same upstream/removal/evidence rules; tag builds through CI.

## Workstreams

### Present path and display — P1

- Fix the current 45 fps / ~24% dropped-frame regression with both VA-API and software Firefox at 720p and 1440p.
- Instrument the presenter/KWin latch path, fences, copy path and per-client `DroidNux.WL` logs.
- Review buffer formats/modifiers, scaling, refresh rate and frame pacing.
- No zero-copy or performance claim without same-device before/after data.

### Mesa, Turnip and Zink — P1

- Keep the Mesa 26.3.1 build reproducible.
- Run the Chrome 4× MSAA visual test on every Mesa bump; never use a pixel-readback detector.
- Document every DroidNux Mesa patch and its fallback.
- Benchmark KWin, Plasma, Firefox and Chrome.
- Report a missing Flatpak GL extension explicitly, never silent software fallback.

### Linux compatibility and Burrow — P1

- Run real workloads: Plasma/KWin, Firefox/Chrome, Flatpak, Electron, development tools, games.
- Classify each failure: Burrow, Android kernel, SELinux, missing service, synthetic filesystem or application.
- Run upstream Burrow tests; add DroidNux compatibility tests.
- Improve `/proc`, `/sys`, cgroup and device visibility only where safe and useful.
- Keep Burrow pinned; upstream fixes first.

### Flatpak and portals — P1

- Audit the document portal and `org.freedesktop.portal.Documents`.
- Verify `/proc/<pid>/root`, `.flatpak-info`, recursive binds, GPU discovery and `/dev/udmabuf`.
- Test Krita, Inkscape, Chrome, an Electron app, a GTK app and a KDE app.
- Test launch/exit, GPU rendering, file chooser, open/save, drag and drop, storage, USB, audio and input.
- Keep filesystem exposure narrow; never expose the session `/tmp`.

### GPU discovery — P2

- Keep the current KGSL provider working.
- Add a provider interface only after auditing DRM nodes, sysfs, ioctls and guest consumers.
- Do not remove the fake KGSL node until Mesa, WebRender and VA paths are verified.
- Add real DRM/Mali/PowerVR providers only with a test device and driver.

### Video — P2

- Validate native VP9 VA-API with `vainfo`, `mpv` and browser decoder selection.
- Add H.264 after deciding SPS/PPS transport: new protocol message or driver-side prepend.
- Add Flatpak VA-API only with scoped sockets, permissions and cleanup.
- Add AV1/HEVC only after checking MediaCodec support per device.
- Proof is the active decoder name plus dropped-frame and CPU measurements.

### Integration and diagnostics — P2

- Session lifecycle, logind, journald, network/DNS, PipeWire, clipboard, storage, input, battery and orientation.
- Phone-side debug overlay: KWin status file, active PID/app, renderer, session FPS/frame time, GPU-process CPU proxy.
- Overlay is read-only, optional and off by default.
- Never show estimates as measured GPU use.

## Order

1. Reproduce and fix the present-path regression.
2. Add display instrumentation and minimal diagnostics.
3. Stabilise Mesa and repeat the MSAA/performance checks.
4. Pick one: Flatpak portals, Linux compatibility or GPU discovery.
5. Video and broader integration.

## Done

A change needs:

- a problem statement;
- a reproducible test;
- before/after evidence on the same device, display mode and workload;
- a rollback path;
- remaining limitations.

No feature is done because it compiles.
