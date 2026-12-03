# Burrow vs DroidDeck: preliminary desktop performance

Checked 2026-12-01. Question: is DroidNux's Burrow layer faster or slower than
DroidDeck's desktop runtime, which no longer uses ptrace/proot? Which is closer
to running natively, and how do the two render on an external display?

Status: **preliminary.** One phone, one kernel, one benchmark harness, plus
display observations. The GPU path is not measured yet.

Test device: OnePlus `CPH2747` (Snapdragon 8 Elite, `SM8850`, Android 17,
15 GB RAM), 457 GB data partition. DroidNux was the debug build
(`app.droidnux.debug`, commit `8201abf`). DroidDeck was `0.7.11`
(`com.droiddeck.launcher`, commit `c6169cb`) with its Ubuntu runtime
(`ubuntu-r1-rc6`), a KDE Plasma desktop session (its state reported
`mode: lxqt`; see "Display and crispness"), and output reported as
1920x1080 at 60 Hz.

## Answer

- **DroidDeck is the closest to native.** Its desktop session is not ptraced
  and has no extra seccomp filter. In this session it behaves like a native
  glibc userland with libc path redirection. Filesystem syscalls match the
  native Android baseline.
- **Burrow costs about 2.5-3x on path-heavy work** and about 1.5x on process
  spawning versus native, while CPU-bound work is unchanged. In absolute terms
  that was ~29 ms extra for 5000 stat+open pairs, or roughly 1.5-3 us per
  syscall. This is the expected cost of trapping and translating paths.
- The trade is compatibility, not speed: Burrow runs a full Debian rootfs with
  arbitrary glibc binaries, apt and Flatpak; DroidDeck's hooked Ubuntu userland
  is faster but less transparent for programs that bypass libc.
- **DroidNux's external display is not using the phone's 60% scale.** It takes
  the monitor's full mode and forces KWin scale 1. The 0.6 setting is
  phone-only. Any blur seen on the monitor was not caused by that setting.

## Method

### Virtual monitor

The physical monitor was disconnected, so the test used scrcpy 5.0.1:

```sh
scrcpy -s 3B15AQ00J5G00000 --new-display=1920x1080/240 --no-audio --stay-awake
```

This creates an Android virtual display (id 44 in this run, `scrcpy`,
1920x1080, 240 dpi, 60 Hz) with `FLAG_PRESENTATION`. Both apps treat it as an
external display: DroidNux through `DISPLAY_CATEGORY_PRESENTATION`, DroidDeck
through its own presentation window. It is a genuine 60 Hz presentation
surface, not a video capture, so it is usable for frame pacing; it is still
composited by SurfaceFlinger and is not a physical panel.

### Workload

A static aarch64 binary (`ddbench`) was built with NDK 30, `-O2 -static`
(ET_EXEC; `-static-pie` segfaulted on this device). The same binary was used in
all three environments. Modes:

- `path ROOT`: recursive `lstat()` plus `open()`/`close()` of every file.
- `open FILE N`: `N` open/close pairs of one file.
- `spawn N`: `N` fork + `exec` of the same binary with a no-op mode.
- `cpu N`: an integer xorshift loop.
- `all ROOT 400`: three rounds of the four above.
- `make ROOT 100 50`: creates 100 directories with 50 empty files each
  (5000 files).

Trees lived on app-private storage, not `/sdcard`: `/root/bt` inside the
DroidNux rootfs, `./bt` under DroidDeck's `files/linuxfs`, and
`/data/local/tmp/bt5000` for the native baseline. Sizes are the same; the
filesystem is the same data partition in each case. An earlier run on
`/sdcard` was discarded because FUSE open latency (about 225 us) swamped the
container difference.

DroidNux was run headlessly, without its desktop UI. The app's live Burrow
invocation was read from `/proc/<pid>/cmdline` and repeated with `run-as`:

```sh
run-as app.droidnux.debug <libburrow.so> -r <rootfs> -b /dev -b /proc -b /sys \
  -w /root -- /bin/sh /root/nux-static.sh
```

That avoids the desktop, its compositor and any input path. DroidDeck was run
in its session by opening Konsole through injected keys and executing a script;
the static binary's working directory was `files/linuxfs`, its runtime root.

Each figure below is the range of three rounds. CPU frequency and thermal state
were not pinned.

## Results

5000 files, 100 directories, static binary, three rounds:

| Workload | Native Android | DroidDeck | DroidNux (Burrow) |
|---|---|---|---|
| Walk 5000 files (`lstat` + `open` each) | 14.8-15.2 ms | 14.1-14.3 ms | 43.5-43.9 ms |
| 4000 open/close | 6.1 ms | 5.8 ms | 15.0-15.1 ms |
| 400 fork + exec | 436-450 ms | 124-146 ms | 654-682 ms |
| CPU loop, 1e8 iterations | 291-331 ms | 288-289 ms | 299-362 ms |
| Create 5000-file tree | 110 ms | 50 ms | 151 ms |

Relative to native: Burrow is 2.9x on the walk, 2.5x on opens and 1.5x on
spawn. DroidDeck is within noise of native on the walk and opens.

DroidDeck's spawn result is below the native Android shell. That is almost
certainly the shell's exec/domain transition cost (SELinux), not DroidDeck
being faster than the kernel. Do not read it as a win over native; the useful
comparison is Burrow vs native.

## What DroidDeck is doing

Evidence from the running session:

- The session shell is `files/linuxfs/bin/bash`; its working directory is
  `files/linuxfs`. `id` inside is root.
- Plasma processes are children of that bash: `startplasma-wayland`,
  `kwin_wayland`, `plasmashell`, `Xwayland`, PipeWire, dbus.
- `TracerPid` is 0 for both bash and kwin. No process named `proot` exists, and
  `Seccomp_filters` is 1 (the ordinary app filter).
- `/proc/<pid>/mountinfo` is the host mount namespace, not a private one with
  `linuxfs` as `/`.
- The APK ships `libfile_redirect_hook.so`, `libhook_impl.so`, `libmain_hook.so`
  and a custom `linker64`, alongside `libproot-loader.so` and
  `proot_profile.py` for other modes.

Conclusion for this session: **not ptrace PRoot.** It looks like a native glibc
userland whose file paths are redirected in libc, launched from the `linuxfs`
directory. That is consistent with the syscall numbers matching native. The
`proot` pieces are either legacy or used by other DroidDeck modes.

## Can apps that bypass libc see host paths? Yes, measured

A static Bionic probe (`ddprobe`) stats and opens absolute paths, so it bypasses
DroidDeck's libc hooks. It was run in the same DroidDeck session as a normal
glibc shell:

| Absolute path | glibc shell (hooked) | static Bionic probe (no hooks) |
|---|---|---|
| `/etc/os-release` | symlink to `../usr/lib/os-release`; Ubuntu 26.04.1 LTS | missing, errno 2 |
| `/usr`, `/home`, `/root` | present in `linuxfs` | missing, errno 2 |
| `/system`, `/data`, `/apex`, `/sdcard` | hidden by the guest view | present, Android host paths |
| `/data/data/com.droiddeck.launcher/files/linuxfs/etc/os-release` | not used | readable: Ubuntu 26.04.1 |
| uid | 0 | 10335 (the app uid) |

So the redirection is in libc, not in the kernel. Static binaries, Go or Rust
programs that issue syscalls directly, and Android/Bionic executables do not get
the Ubuntu view; they see the Android root and can only reach Ubuntu files at
their real host path.

Burrow does not have that hole. The same static probe under Burrow sees the
guest:

| Absolute path | static Bionic probe under Burrow |
|---|---|
| `/etc/os-release` | Debian GNU/Linux 13 (trixie) |
| `/usr/bin/bash` | present |
| `/system`, `/data`, `/apex` | missing |
| uid | 0 (inside the guest) |

That is the compatibility difference: Burrow translates at the syscall
boundary, so libc or no libc does not matter. DroidDeck's approach is faster
(previous section) but assumes the program goes through libc.

In practice, the split follows how the program is built:

- **Fine in DroidDeck:** glibc-dynamic desktop software, which is almost all of
  a KDE desktop: Plasma, Konsole, Dolphin, Firefox, LibreOffice, Steam and Wine,
  Python, Node/Electron, Java. They call libc for file access, so the hooks apply,
  including to dynamically linked child processes that inherit `LD_PRELOAD`.
- **Not fine without help:** static binaries, Go programs (the Go runtime issues
  syscalls directly), static-musl Rust builds, Android/Bionic tools, and any
  program using raw syscalls. They see Android's `/`, `/system` and `/data`.
  Typical symptoms are not a crash but "not found": no `~/.config` under
  `/root`, no `/etc/ssl/certs`, no `/usr/share`, so the tool starts with defaults,
  fails TLS, or cannot read its data. Relative paths and `/sdcard` still work,
  which is why the benchmark itself ran.
- **Burrow:** the same static tool sees Debian's `/etc`, `/usr` and `$HOME`, so it
  behaves as it would on a normal Debian machine, at the measured syscall cost.

So DroidDeck's desktop is genuinely fast for normal GUI software, while a
developer installing Go/Rust CLIs or static tools may still need its proot mode
for those programs. DroidNux pays a small, uniform tax so those tools work the
same way as everything else.

## Display and crispness

- DroidNux's phone desktop is rendered at `DEFAULT_SCALE = 0.6`
  (`DesktopSettings.scale`), i.e. 60% of the phone surface. The saved
  `kwinoutputconfig.json` from the phone session confirms 762x1662 on the
  1272x2772 panel. That is a deliberate performance choice, and it makes small
  text soft on the phone.
- On an external display DroidNux does not use that scale.
  `ExternalDesktop.onSurface()` passes the presentation's full size to
  `DesktopHost.attach()`, which starts or resizes the display server to it and
  explicitly sets KWin's output scale to 1 ("A monitor is not a phone"). The
  virtual 1920x1080 display therefore runs 1:1.
- The session menu hides the resolution/interface controls on the monitor
  because they only size the phone desktop. To get the phone's desktop at full
  resolution anyway, set `scale=1.0` and `uiScale=0.6` in
  `files/desktop-settings.properties` and restart the session: same text size,
  full pixel resolution. That does not change the monitor path.

Two desktop sessions did not actually run at once. DroidDeck held the virtual
display with a presentation window; DroidNux's KWin session was stopped at that
point, with only its app and `:desktop` service left on the phone. It looks like
"both open" because the app UI stays on the phone while DroidDeck owns the
monitor.

DroidDeck's state reported `mode: lxqt` while Plasma processes were running.
That needs checking before treating the two desktops as the same environment.

## Limitations

- The benchmark binary is static Bionic, so it bypasses DroidDeck's libc path
  hooks. DroidDeck's numbers are therefore a **native syscall baseline**, not a
  measurement of its hook cost inside a normal glibc app. Burrow translates the
  same binary's syscalls at the kernel boundary, so its numbers are
  representative. A dynamic glibc build, compiled inside each userland, is
  needed to price DroidDeck's hooks.
- The two userlands are different (Debian trixie vs Ubuntu) and package
  versions differ. The kernel, storage and benchmark binary are the same.
- The spawn test does not assert the child's exit status. DroidDeck's very low
  spawn time is consistent with avoiding Android's exec transitions, but a
  failed exec would look similar. Re-run with status checks before quoting it.
- The phone had an accessibility service enabled, Firefox and other apps
  resident, and no thermal control. Absolute numbers will vary; relative
  differences were stable across rounds.
- GPU and frame pacing are not measured. Both stacks advertise Turnip/Zink, but
  DroidNux uses its own Wayland compositor and DroidDeck uses its own
  presentation path; a fair comparison needs the same resolution, scale,
  desktop and scene.

## Next steps

1. GPU/FPS on the same virtual 1920x1080 display: `glmark2` or `vkcube` in both,
   plus SurfaceFlinger frame timing. Match the render resolution first; DroidNux's
   phone scale does not apply on the monitor.
2. Build the benchmark dynamically in each guest (glibc) and run it in the
   desktop session, so DroidDeck's path hooks are included.
3. Add child-status checks to the spawn test.
4. Confirm DroidDeck's desktop mode (LXQt vs Plasma) and use the same desktop on
   both sides.
5. Repeat on a second device without an accessibility service to separate the
   UI from the container findings.

## Other observation from the same session

The Apps tab's first-open hitch is mostly a debug-build cost. On the same
phone, the first Apps composition produced 150-175 ms main-thread frames in the
debug build and 30-50 ms in a minified release-config build (R8 + resource
shrinking, temporary `bench` build type signed with the debug key, same data).
Preloading the store catalog at startup removed the later category-count update,
so the counts are final on first paint. See the uncommitted `HomeScreen.kt`
change in `feature/reinstall-full-setup` at the time of writing.
