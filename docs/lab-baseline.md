---
title: DroidNux Lab baseline
summary: Pinned source, submodule, Mesa and device baseline for the experimental Lab branch, plus the known present-path regression.
type: working-document
status: active
created: 2026-12-06
updated: 2026-12-06
---

# DroidNux Lab baseline

This is the baseline [Lab plan](lab-plan.md) work starts from. Update it when
the baseline intentionally moves.

## Source

- Repository: `bjornclauw/droidnux`
- Lab branch: `experiment/droidnux-lab` at `22bfd14` (“Docs: date the 26.3.1
  result”), tracking `origin/experiment/droidnux-lab`.
- Parent: `26918e5` (“Mesa 26.3.1-dn1: remove the Chrome MSRTSS override”), the
  local tip of `experiment/mesa-26.3.1`. The Lab branch adds one docs commit.
- The Lab branch is identical to `feature/gpu-acceleration` at `22bfd14`.
- `origin/experiment/mesa-26.3.1` is one commit behind its local branch
  (`bfb8071` vs `26918e5`); the Lab branch includes the local commit.

## Submodules

`git submodule status` at the baseline:

```text
305b759a09d4b143e0de4d6ff3dd91a042708d5d container/src/main/cpp/burrow (heads/main)
12ffd1f9dc56fcea79d2f742f424301ae668d663 third_party/libffi (v3.8.0)
3d8327f5c8727702c5b14730c32d70b30e2ae106 third_party/plasma-wayland-protocols (v1.16.0)
87cc8a8728a923fc57938faa81ba0e74f34ecdc7 third_party/wayland (1.26.0)
ee78491a237eaff9389a0ccf8680521d074407d3 third_party/wayland-protocols (1.49)
```

Upstream Burrow `main` advanced to `b7bb802` when fetched on 2026-12-06; the Lab
branch remains pinned to `305b759` until a Burrow update is tested.

## Mesa

- Version: `26.3.1`
- SHA-256: `4e4e438eac7b840a9383988cbb7c08dad8041da544b9319fc26d319fa7348961`
- DroidNux revision: `1` (`26.3.1-dn1`)
- Release tag: `mesa-26.3.1-dn1` at `22bfd14`
- `Component.kt` points Mesa at the fork release `mesa-26.3.1-dn1`.
- Mesa 26.3.1 dropped the upstreamed `0006` KGSL poll and `0010`/`0011` Zink
  MSRTSS patches; the other eight WSI/Turnip/Zink patches are kept.
- The build needs a private `wayland-protocols` 1.49; its `frozen` attributes
  are stripped for the runtime scanner.

## Reference device

- OnePlus CPH2747, Adreno 840, Android 16, kernel `6.12.69-android16`.
- External display mode: 1920×1080 @ 60 Hz.
- Last known device state (2026-12-06): the external-monitor APK is installed
  (`app.droidnux` release `0.0.1-dev`; `app.droidnux.debug`
  `0.0.1-dev+406cdd5`), with guest session Mesa `26.2.5-dn9`. The Lab APK has
  not been installed yet.
- ADB was disconnected at the last check; confirm the device state before
  measuring.

## Known issue to fix first

Mesa 26.3.1-dn1 presents a 60 fps YouTube VP9 stream at ~45 fps and reports
~24% dropped frames at both 720p and 1440p. The same drop appears with the
normal software-decoding Firefox profile, and it persisted across a session
Mesa rollback and the external-monitor/pre-Chrome branches. VA-API decode is
fast (~0.37 ms/frame), so this is a present/pacing problem, not decode. The
current suspect is the DroidNux presenter/KWin latch path
(`PRESENT_LEAD_NS`, `arm_frame_timer`, `DroidNux.WL` copy path, stats overlay
`frameMs` being copy+submit only).

The Firefox VA-API test is paused: Firefox ESR statically blocks
`DMABUF_SURFACE_EXPORT` for all Mesa, so there is no supported pref to enable
the zero-copy export on ESR.

## CI and release caveats

- `build.yml` runs the debug APK, container unit tests and lint.
- `mesa.yml` runs Mesa/Flatpak builds on `main`, `phase*` and Mesa tags, not on
  the Lab branch.
- Release APKs are signed with the Android debug key; there is no release
  keystore in the workspace. A user-facing release needs a signing decision.
