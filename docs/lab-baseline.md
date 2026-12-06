# Lab baseline

## Device

- OnePlus CPH2747, Adreno 840, Android 16, kernel 6.12.69.
- External display: 1920×1080 @ 60 Hz.

## Stack

- Burrow runtime; Debian trixie; Plasma/KWin on Wayland.
- Mesa 26.3.1-dn1: Turnip, Zink, separate session Mesa and Flatpak GL extension.
- Firefox ESR: software video decode by default.
- Chrome Flatpak: DroidNux GL extension.

## Current issue

- YouTube VP9 at 720p and 1440p presents at ~45 fps/~24% dropped frames.
- The normal software Firefox profile drops the same; VA-API decode is ~0.37 ms/frame.
- Presenter/KWin pacing is the current suspect.
- Firefox VA-API is paused: ESR statically blocks `DMABUF_SURFACE_EXPORT` for Mesa.

## Patch compliance

- Burrow: clean upstream submodule; no local patch or fork. Compliant.
- Plasma source patches: Debian source overlay, versions pinned; no fork. Gap: patch files lack upstream links and drop conditions.
- Plasma runtime shims: unconditional `LD_PRELOAD`; no KWin/Qt version gate or measured before/after. Not compliant with the measurement/reversibility rules until gated and measured.
- Mesa: patches documented; the upstreamed patch was dropped. Compliant.

## Next

Reproduce the present regression, capture `DroidNux.WL` and presenter/KWin timing, then fix the pacing path.
