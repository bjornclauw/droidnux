---
title: How should the Omarchy wallpaper browser work?
summary: Choose the layout for browsing every Omarchy background and applying one, with the DroidNux default reset.
status: answered
type: choice
topic: ui
options:
  - Preview, then apply
  - Grouped themes, tap to apply
sketches:
  - ../sketches/01-wallpapers-preview.html
  - ../sketches/01-wallpapers-grouped.html
created: 2026-12-01
updated: 2026-12-01
---

# How should the Omarchy wallpaper browser work?

## Question

In Settings (and in onboarding), the user browses every background in the Omarchy
themes, previews it, applies it to the desktop and gets a matching Material You
palette, or resets to the DroidNux default. How should that screen be laid out?

## Why it matters

- **Preview, then apply** gives each wallpaper enough room to judge it and makes
  applying deliberate. It costs one extra tap and a longer scroll because the
  preview sits above the full 16-background grid.
- **Grouped themes, tap to apply** shows every background at once under its theme
  name and applies in one tap. It is faster to scan, but the thumbnails are small
  and a tap applies immediately, so a mis-tap changes the whole desktop.

Both versions keep the default action with the selected wallpaper. The
onboarding step uses the same screen with **Use default**, and applies the
choice once the desktop is available.

## Answer

**Preview, then apply**, with the default pane removed. The selected wallpaper
sits in a compact sticky header with icon buttons for Apply, Reset, Dark, Light
and Upload beside it; the filter chips stay with that header while the full grid
scrolls underneath.

Also decided:

- Every background from **all Omarchy versions**, deduplicated so the same
  artwork appears once; files named `omarchy` are skipped.
- Reset returns to the default wallpaper and derives its Material You colours
  exactly like a custom wallpaper; Breeze style/icons, panel height **50** and
  fonts **11** (small **9**) are restored with it.
- **Dark/Light** are icon buttons, **Dark** by default, and re-theme the current
  wallpaper (or the default) immediately. Apply and Reset keep the chosen mode,
  and Reset uses Breeze light icons in light mode. Light generates the same
  wallpaper's light Material You scheme for Plasma, Konsole and pywal; the dark
  path and its scheme stay unchanged.
- **Upload** picks an image and keeps it in the app's **Uploads** gallery across
  restarts. Uploaded images are applied and themed exactly like an Omarchy
  wallpaper, and can be removed with the X on their thumbnail; removing the
  applied upload returns to the default theme. Omarchy thumbnails never show
  the X.
- The picker also appears in onboarding, with **Skip** and **Use default**.
- Theming is a **one-shot generator**, not a daemon: the app writes the image and
  all the files (the Plasma colour scheme, the Konsole scheme including
  opacity/blur, the Starship palette and pywal), then starts a hidden one-shot
  launcher that makes the running Plasma and Konsole reload them. No KDE Material
  You Colors service runs on the desktop.
- Starship and its Nerd Font are downloaded at setup.

