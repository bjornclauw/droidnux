# Foreground app debug overlay

Feasibility of a phone-side debug view for the app that owns the active Linux window. Verdict:
**possible in a reduced form**. The active window, its PID and the session's rendering path are
retrievable; per-app FPS, GPU time, decoder state and copy path are not.

Claims marked **[device]** were tested on the OnePlus/Adreno 840 on 2026-12-03, branch
`feature/gpu-acceleration`. **[code]** is repository evidence; **[api]** is a primary KWin/Chromium
source; **[inferred]** is reasoning without a direct test.

## What is actually retrievable

| Data | Verdict | How |
|---|---|---|
| Active/maximized window caption, app id, resource class, geometry, output | **Yes** | KWin scripting `workspace.activeWindow`; `/KWin getWindowInfo(uuid)` also returns these **[device][api]** |
| Window PID | **Yes** | KWin scripting `window.pid`; **not** present in `getWindowInfo` **[device][api]** |
| Fullscreen / maximized state | **Yes** | `fullScreen`; `getWindowInfo` has `maximizeHorizontal`/`maximizeVertical`; scripting derives maximized from `clientArea(MaximizeArea)` or the `maximizedChanged` signal |
| Process is using Turnip/Zink, a render node or forced software | **Mostly** | `/proc/<pid>/{maps,fd,environ}`; the existing `droidnux-gpu-check` already does this **[device][code]** |
| Browser GPU process / `--use-gl=disabled` | **Yes** | Inspect Chrome's child processes and cmdlines **[device][code]** |
| `chrome://gpu` contents, GPU crash count | **No (running browser)** | Requires DevTools/remote debugging enabled at launch, or reading the page by hand |
| Active video decoder (`kVideoDecoderName`) | **No (running browser)** | In-process; `chrome://media-internals` is not remotely readable without CDP at launch |
| Firefox WebRender/decode state | **No (running browser)** | `about:support` is in-content; Marionette/WebDriver must be enabled at launch |
| Per-app FPS, frame times, dropped frames | **No** | No KWin API; only the global presenter counters (`Presenter.frameCount`, `frameTimeTotalNanos`) |
| Per-app GPU busy/clock | **No** | KGSL has no per-client usage stats; Android 16 SELinux denies even the global KGSL sysfs to the app |
| GPU-process CPU time (proxy) | **Yes** | Same-UID `/proc/<pid>/stat`; tracks GPU work only indirectly |
| Per-app decoder/VA session | **No** | VA-API state lives inside the client; `vainfo` lists profiles, not sessions |
| Per-app copy path | **No (by construction)** | DroidNux's compositor sees one Wayland client, KWin; per-app buffers are already composited |

The important distinction is **rendering vs decoding**. `chrome://gpu` saying "Video Decode:
Hardware accelerated" is a feature status, not proof for the current stream; without CDP the debug
overlay can only show that the browser's renderer is on the GPU and that the VA driver is (or is
not) loaded in its process.

## Per-app GPU load is not available

This is the metric that looks most available and is not, so it is worth recording the evidence.
The conclusion was tested by a second, adversarial research pass against the KGSL source, the
on-device SELinux policy and the Android GPU service; it held.

**The app cannot read KGSL at all.** On Android 16, the KGSL sysfs files are labelled
`vendor_sysfs_kgsl`; the on-device policy (`/vendor/etc/selinux/vendor_sepolicy.cil`) grants those
files to `surfaceflinger`, the thermal engine, `vendor_hal_perf` and the init shell, not to
`untrusted_app`. DroidNux's targetSdk 36 maps to `untrusted_app_34`. Confirmed live: `adb shell`
and `run-as` both get `Permission denied` on `gpu_busy_percentage`. So even the **global** busy
percentage is not available to the overlay; `Stats.kt:153-154` cannot read it, and
`StatsOverlay.show()` hides the GPU cell when the value is null. Expect the existing stats
overlay's GPU tile to be empty on this device. (The ODM precompiled policy is binary and was not
decompiled; the vendor/plat/system_ext text policies have no `untrusted_app` allow.)

**The fdinfo route does not exist for KGSL.** On a mainline DRM driver, per-client GPU time is
exposed through `/proc/<pid>/fdinfo/<fd>` as `drm-engine-<name>` and `drm-client-id` (the Linux
`drm-usage-stats` interface). KGSL is not a DRM driver, and DroidNux's fake
`/dev/dri/renderD128` answers only `DRM_IOCTL_VERSION`. On the device, Chrome's GPU process had six
open `/dev/kgsl-3d0` fds; every fdinfo contained only:

```text
pos:    0
flags:  02400002
mnt_id: 29314
ino:    1921
```

No `drm-*`, `kgsl-*` or GPU-time line. The OnePlus SM8850 KGSL source confirms it: there is no
`show_fdinfo` in `kgsl.c`, no per-context busy sysfs/debugfs node, and the per-process debugfs
entries are memory only (`kgsl_debugfs.c:411-425`). `kgsl_pwrctrl_busy_time()` is device-global
(`kgsl_pwrctrl.c:1249`). This is why tools such as `nvtop` or `intel_gpu_top` have nothing to read
here: their per-process numbers come from driver fdinfo.

**Tracepoints carry a context id, not a PID.** `/sys/kernel/tracing` is mounted for the
`readtracefs` group; the app is not in it, and the `adreno_cmdbatch_*` formats are denied even to
the shell. The readable `kgsl_pwrstats` event is session-global (`busy_time`, `ram_time`,
`context_count`). The cmdbatch payload has `ctx=%u`, with no PID; mapping it to a process needs
the privileged context stream. Enabling tracing is also a state change, not a read.

**Android exposes memory and per-UID work, not per-app load.** `dumpsys gpu` has two useful
sections, both shell-only:

- **Per-PID GPU memory** ("Memory snapshot for GPU 0"), e.g. Chrome's GPU process at about 241 MB;
- **Per-UID GPU work** ("GPU work information (eBPF enhanced)"), with
  `total_active_duration_ns`, `total_inactive_duration_ns` and an active ratio. On this device the
  `app.droidnux.debug` UID showed 77.45% active while Chrome was up.

The per-UID number is the one genuinely better-than-global metric, but **every guest app shares the
DroidNux UID**, so it measures the session, not the active app. It is also periodically cleared by
`GpuWork`, so consecutive samples must not be treated as a cumulative counter.

**Can the Android app itself read that per-UID number? No, not on a stock phone.** The data exists
in the `gpu` binder service, but the access path is closed:

- `GpuService::doDump()` — which implements `--gpuwork` — allows only `AID_SHELL` or a caller with
  `android.permission.DUMP` (`services/gpuservice/GpuService.cpp`).
- `IGpuService` has no GPU-work getter. Its `shellCommand()` handles only `vkjson` and `help`; it
  does not expose `--gpuwork`.
- `adb shell dumpsys gpu --gpuwork` works; `run-as app.droidnux.debug dumpsys gpu --gpuwork`
  fails with `FAILED_TRANSACTION`.
- `DUMP` is not a runtime permission an app can request or a user can grant normally. The app
  cannot execute the dump as itself.
- Perfetto's Android GPU source runs in privileged `traced_probes`; it is not app-reachable either.

A phone-side number would therefore need one of: **Shizuku** (shell UID via ADB/root), **root**, or
an **ADB sidecar** that writes the session number to a file the app reads. Those are debug/developer
options, not something the normal app can do. If none is present, the overlay must omit the GPU
percentage and show only the renderer verdict and the CPU-time proxy.

**What remains for the phone UI.** The app's **renderer path** (Turnip/Zink, render node, software,
Chrome GPU child) is definitive. The best app-reachable load proxy is the **GPU-process CPU time
delta** from the same-UID `/proc/<pid>/stat`: for Chrome, its GPU process's utime/stime slope
tracks compositing and video work, but it is CPU time, not GPU time. Display FPS/frame time from
the presenter is global. Label all of these as proxies except the renderer verdict.

True per-app load would need new Turnip/Mesa accounting of command submissions or timestamps per
guest PID (submits and bytes are cheap; calibrated GPU time is not available on this KGSL stack),
or Android root/perfetto/debugfs access. Neither belongs in v1.

## Verified path

### 1. KWin scripting can read the active window

The session bus exposes the scripting interface (introspected on device) **[device]**:

```text
method int org.kde.kwin.Scripting.loadScript(QString filePath, QString pluginName)
method void org.kde.kwin.Scripting.start()
method bool org.kde.kwin.Scripting.unloadScript(QString pluginName)
method bool org.kde.kwin.Scripting.isScriptLoaded(QString pluginName)
```

A script loaded this way sees the same properties the API documents **[api]**:

```js
var w = workspace.activeWindow;
w.pid; w.caption; w.resourceClass; w.desktopFileName;
w.fullScreen; w.frameGeometry; w.output;
```

`queryWindowInfo()` is an interactive picker and must not be used for polling. The non-interactive
`getWindowInfo(uuid)` returns a map with `caption`, `desktopFile`, `resourceClass`, `fullscreen`,
`maximizeHorizontal`, `maximizeVertical`, geometry and `uuid`, but **no PID** **[device]**.

### 2. A script can push the data to a helper

KWin scripts cannot write files. `console.log` is not usable here either: KWin is started directly
by `startplasma-wayland`, not as a systemd user unit, and its output is not in the user journal
**[device]**. The working channel is `callDBus` to a small helper service.

The prototype used a ~50-line Python service with `Gio` (already installed, no new packages) and a
KWin script. The script sends JSON on window activation:

```js
function report() {
    var w = workspace.activeWindow;
    if (!w) return;
    callDBus("org.droidnux.status", "/status", "org.droidnux.Status", "Update",
        JSON.stringify({ pid: w.pid, caption: w.caption, app: w.desktopFileName,
                         full: w.fullScreen }));
}
workspace.windowActivated.connect(report);
report();
```

The helper writes `/tmp/.droidnux-gpu-status` atomically. Actual captured output **[device]**:

```json
{"pid":21912,"caption":"GPU Performance Check - Google Chrome","app":"google-chrome","full":false,"maxH":true,"maxV":true}
```

`maxH`/`maxV` were computed against `workspace.clientArea(KWin.MaximizeArea, w)`; the window was
maximized. `getWindowInfo` would give the same state directly if the overlay ever needs only the
identity fields and already has a UUID.

### 3. The app can inspect the process

`SessionPause.kt:62-74` already enumerates guest processes that run `libburrow.so` and reads their
`/proc/<pid>/stat`; the same process can read `maps`, `fd` and `environ` for the PID from the
status file. No new Burrow and no shell per refresh are needed.

This must inspect the **process family**, not only the window PID. Chrome's window PID is the
browser process; GPU work is in the `gpu-process` child. On the test device
`droidnux-gpu-check chrome` reported the GPU process (PID 22030) with a render node, while the
browser process (PID 21912) also had a render-node fd; four renderer children had no GPU driver.
A verdict from the window PID alone can therefore be misleading in both directions.

## Proposed v1

**Guest side**

- `droidnux-statusd`: a read-only Python/Gio service that owns `org.droidnux.status` and writes
  `/tmp/.droidnux-gpu-status` with `pid`, `caption`, `app`, `fullscreen`, `maximized`, geometry,
  output and a timestamp. Use the existing atomic-write pattern (KWin patch
  `0004-Wayland-backend-the-output-s-orientation.patch:116-118`; file paths in
  `DesktopEnvironment.kt:106-114`).
- A KWin script installed with the session, sending on `windowActivated`, `windowAdded`,
  `windowRemoved`, `fullScreenChanged`, `maximizedChanged` and once at startup. Reload it when KWin
  restarts.
- Start the helper from `droidnux-session` beside the launch loop. It is event-driven; no polling.

**Phone side**

- Read the JSON at about 1 Hz only while the debug toggle is on and the external desktop is active,
  with a staleness badge based on the timestamp.
- Show the active window (caption, app id, PID, fullscreen/maximized), then compute the renderer
  verdict in the app from `/proc` (Turnip/maps, render node, forced software, Chrome family and
  `--use-gl=disabled`).
- Add the data the app can actually read: presenter FPS/frame time, memory and battery from
  `StatsSampler`, the **GPU-process CPU time delta** as a labelled proxy, and the session EGL
  renderer/`vainfo` profiles from the checker. Do **not** show a KGSL busy percentage: the app
  cannot read it on this build.
- If a privileged source is available, show the per-UID session GPU number separately: Shizuku or
  an ADB sidecar runs `dumpsys gpu --gpuwork`, and the app reads the result. Label it
  **"Linux desktop GPU (session)"** — it includes KWin and every guest app. Omit the row entirely
  when the source is absent; never make it a hard dependency.
- Mark the video line explicitly as "not observable" instead of guessing from `chrome://gpu`.
- Put it in the Touchpad tab or Home controls, not only in `DesktopActivity`'s quick menu: the phone
  is the screen left over when the monitor has the desktop.

**Dev/validation only (adb, not the phone UI)**

- `adb shell dumpsys gpu` gives per-PID GPU memory and the per-UID eBPF work section; use it for
  A/B measurements and to calibrate the CPU proxy. It is shell-only, and the per-UID map is cleared
  periodically.
- The existing stats overlay's GPU tile should be treated as broken on this device: either hide it
  when `gpu_busy_percentage` is unreadable or replace it with the proxy. That is a separate small
  fix, not part of the overlay v1.

## Limits and hazards

- **Per-app FPS/GPU/decode/copy path are out of scope** for v1; do not add fields that imply them.
- **The app cannot read KGSL sysfs at all** on Android 16 (SELinux), so there is no in-app global
  GPU busy either. The per-UID eBPF number is shell-only and session-wide; it needs Shizuku, root or
  an ADB sidecar. `DUMP` is not a grantable runtime permission.
- `getWindowInfo` has no PID, so the scripting path is required for the key field.
- A maximized window has no single scripting property; use `getWindowInfo` or compare geometry.
- Chrome's GPU crash count is only in `chrome://gpu`; `--use-gl=disabled` and the GPU child are the
  external substitute.
- The status file is a hint, not an authority: if it is old, hide the active-window section.
- The GPU-process CPU number is a proxy: a 2D or compositor-only app may show no GPU-process CPU
  while its frames are still composited on the GPU.
- KWin must be running for the script; a session restart needs the script and helper restarted.
- Keep it read-only and off by default. No keystroke/clipboard channel and no `/tmp` exposure to
  Flatpak.

## Evidence commands

```sh
# scripting interface
qdbus6 org.kde.KWin /Scripting

# window info, with a UUID from the scripting API
qdbus6 --literal org.kde.KWin /KWin getWindowInfo '{5a2e21a6-ff5a-420c-af69-68a9e202915a}'

# process family of the active app
droidnux-gpu-check chrome
droidnux-gpu-check 21912

# KGSL access from the guest, adb shell and run-as (denied today)
ls /sys/class/kgsl/kgsl-3d0/
adb shell cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage
adb shell run-as app.droidnux.debug cat /sys/class/kgsl/kgsl-3d0/gpu_busy_percentage

# policy: who may read vendor_sysfs_kgsl
adb shell 'grep vendor_sysfs_kgsl /vendor/etc/selinux/vendor_sepolicy.cil'

# per-process GPU time: absent for KGSL fds (only pos/flags/mnt_id/ino)
cat /proc/<gpu-process-pid>/fdinfo/*

# shell-only: per-PID GPU memory + per-UID GPU work (eBPF)
adb shell dumpsys gpu --gpuwork

# the app's own attempt is denied
adb shell run-as app.droidnux.debug dumpsys gpu --gpuwork

# app-reachable proxy: the GPU process's CPU time
cat /proc/<gpu-process-pid>/stat
```

See [Measurement](measurement.md) for the rest of the checks and [Roadmap](roadmap.md) for
priority. This page replaces the earlier speculative design note.
