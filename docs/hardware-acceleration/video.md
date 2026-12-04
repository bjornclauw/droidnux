# Video decoding

Which codecs can use hardware, where the paths stop, and what must be measured first.
Claims are marked **[code]**, **[device]** or **[inferred]**.

## What the VA-API driver exposes

`guest/va/droidnux_drv_video.c` advertises exactly one profile and one entry point:

- `441` `static const VAProfile profiles[] = {VAProfileVP9Profile0};`
- `457-463` `VAEntrypointVLD` only.
- `745` `context->codec = profile == VAProfileVP9Profile0 ? DNX_VIDEO_VP9 : 0`.
- `400-437` `vp9_end_picture()` forwards the VP9 bitstream; hidden frames are synthesized.
- Surfaces are NV12/YUV420 linear, max 8192, no imported memory (`537-578`); they are exported as
  dma-bufs with `DRM_PRIME_2`/linear NV12 (`690-726`), which is what Firefox and Chromium import.
- Encoding and VA post-processing are unimplemented: `PutSurface`, `PutImage`, subpictures,
  `Lock/UnlockSurface` and display attributes return `VA_STATUS_ERROR_UNIMPLEMENTED`
  (`1167`, `1204-1231`).
- The default socket is `/tmp/.droidnux-video` (`video_protocol.h:23`;
  `droidnux_drv_video.c:222-234`), overridable with `DROIDNUX_VIDEO_SOCKET`.

The app side can already instantiate MediaCodec H.264: `DNX_VIDEO_H264 = 2` is in
`display/src/main/cpp/core/video_protocol.h:28-31`, and `video_decoder.cpp:84-89` maps it to
`video/avc`. The guest driver never sends codec 2. HEVC and AV1 have no protocol enum or driver
path. **[code]**

## Codec matrix

| Codec | Native VA-API / mpv | Firefox ESR | Chrome Flatpak | Flatpak players |
|---|---|---|---|---|
| VP9 | Hardware (only profile) | Software by default; `droidnux-firefox-vaapi` test overlay | Hardware only if the VA driver reaches the sandbox | No VA driver today |
| H.264 | Software; profile not advertised | Software (`libavcodec61`) | Unverified actual decoder; app side exists | No |
| HEVC | Software; no profile | Software | Unverified; no protocol enum | No |
| AV1 | Software; no `DNX_VIDEO_AV1` | Bundled Dav1d software | YouTube AV1 software | No |
| Encode/post | Unimplemented | n/a | n/a | n/a |

`libva-utils` (`vainfo`) is not installed by default in `DesktopEnvironment.kt:157-214`.
`mpv`/`ffmpeg` are not in the desktop package list either; their VA-API was inferred from the
driver and protocol comments, not measured in this session.

## YouTube and codec choice

YouTube offers `avc1`, `vp9` and `av01`; Chrome commonly negotiates AV1 (`av01…`) at higher
resolutions. A VP9-only driver cannot hardware-decode AV1. Forcing VP9 can make a hardware path
possible, but only after the VA driver is available to Chrome/Flatpak; forcing H.264 would also
need the H.264 driver work below. `chrome://gpu`'s *Video Decode: Hardware accelerated* is a
feature status, not proof that the current stream used VA-API. Check
`chrome://media-internals` → `kVideoDecoderName` (`VaapiVideoDecoder` versus
`FFmpegVideoDecoder`/`Dav1dVideoDecoder`). **[device]**

## Firefox

`container/src/main/assets/desktop/firefox-prefs.js:2` sets
`media.hardware-video-decoding.enabled=false`. The reason is recorded in
`DesktopEnvironment.kt:613-615`: VA-API decoding through the app costs Firefox more CPU than
software because it reimports every frame, so it stays off (the cited `PLAN.md` is missing from
the tree). Firefox renders WebRender on the GPU but decodes on the CPU and installs
`libavcodec61` for that (`DesktopEnvironment.kt:208`). Keep the preference until an A/B
measurement shows otherwise; copy the reason into the prefs file. **[code]**

### Test overlay

`droidnux-firefox-vaapi` (menu entry **Firefox ESR (VA-API VP9 test)**) starts a separate profile
with the VA-API prefs enabled and AV1 disabled, so the normal Firefox profile is untouched.
`--no-remote` keeps it independent, so links from other apps will not open in the test window. It
creates `~/.config/droidnux/firefox-vaapi/user.js` on each launch with:

```js
media.hardware-video-decoding.enabled = true
media.hardware-video-decoding.force-enabled = true
media.ffmpeg.vaapi.enabled = true
widget.dmabuf.force-enabled = true
gfx.webrender.all = true
media.av1.enabled = false
```

It also sets `MOZ_DISABLE_RDD_SANDBOX=1` (test-only: this relaxes the RDD sandbox so it can reach
the VA driver and render node; do not copy it to the normal profile), `MOZ_LOG=FFmpegVideo:5` and
`MOZ_LOG_FILE=~/firefox-vaapi.log`. Firefox appends a process suffix, so look at
`ls ~/firefox-vaapi.log*`; the RDD child file holds the decode lines. `media.av1.enabled=false`
only removes AV1 from negotiation: YouTube may then choose VP9 **or H.264**. The driver has no
H.264 profile, so confirm the stream is VP9 (`vp09`) in YouTube's *Stats for nerds*, not just by
resolution. **[code]**

Measure before changing the default:

1. `sudo apt install libva-utils mpv`, then `vainfo`; expect VP9 Profile 0/VLD.
2. `mpv --hwdec=vaapi --msg-level=vd=v <vp9.webm>`; expect `Using hardware decoding (vaapi)`.
3. Launch the overlay. The menu/FIFO launcher does not pass URLs, so paste the YouTube URL into
   the test window (or run `droidnux-firefox-vaapi <url>` from Konsole). Check `about:support`
   (Compositing = WebRender, hardware decoding available), `ls ~/firefox-vaapi.log*` for VA-API
   lines, and *Stats for nerds* for `vp09`.
4. Compare CPU and dropped frames against the normal profile's software decode. A second launch
   while the test profile is open hits Firefox's profile lock; close it first. If it loses, leave
   the default off; the overlay is disposable.

### Measurement result (2026-12-04)

The test overlay works: the RDD log shows `VA-API frame` at ~0.37 ms average decode (1093 frames).
YouTube VP9 at **1440p60** and **720p60** dropped ~24% in both cases (2682/11038 and 158/639), i.e.
~45 fps presented regardless of resolution. The **normal Firefox profile** (software video decode)
at 1440p also dropped ~24%, so the drop is not caused by VA-API.

`DMABUF_SURFACE_EXPORT` is statically blocklisted for all Mesa in Firefox ESR 153.8;
`widget.dmabuf-export.force-enabled` is Nightly-only, so there is no pref override.
`HW_DECODED_VIDEO_ZERO_COPY` is available, but the export leg is blocked, so Firefox falls back to
an extra composite/copy.

The session Mesa was rolled back to `26.2.5-dn10` for an A/B; KWin and Firefox loaded
`libgallium-26.2.5.so`, but the ~24% drop remained. Moving the mouse (GPU boost) did not change it,
and the phone was not thermally throttled. The current suspect is DroidNux's external-display frame
pacing: the latch-paced presenter, `PRESENT_LEAD_NS`, `arm_frame_timer(pending ? 3 : 1)`, and the
KWin pacing shim. VA-API/decode is not the cause. The test is paused; the external-monitor branch
continues.

### AV1 scope (not implemented)

YouTube's high-resolution default is often AV1. The driver and app currently have no AV1 path:
`DroidNux` has no `DNX_VIDEO_AV1`, no `VAProfileAV1*`, and `video_decoder.cpp` maps only VP9 and
H.264. Adding it needs:

- a new `DNX_VIDEO_AV1` protocol value and `video/av01` mapping in `video_decoder.cpp`;
- `VAProfileAV1Profile0` (8-bit) in the driver, `va_dec_av1` Begin/Render/EndPicture handling,
  and the AV1 OBU/sequence/frame-header assembly; the existing `DRM_PRIME_2` NV12 export can stay;
- MediaCodec initialization data (sequence header/CSD), tile/frame grouping and `show_existing_frame`
  handling; `video_decoder.cpp` currently sets the MediaFormat once at `DNX_VIDEO_OPEN`;
- a check that the device actually has a `video/av01` hardware decoder (Android 14+); if it falls
  back to a software decoder, there is no win;
- 10-bit/HDR AV1 would need P010, not the current NV12 surfaces, so scope it out first.

DroidDeck is not a reference for AV1: its `tools/linuxfs/preload/vdec.c` V4L2 shim accepts only
H.264/HEVC. Do AV1 only after the VP9 overlay proves the Firefox → VA-API → WebRender dma-buf
import is a CPU win; otherwise it adds a large bitstream/protocol surface without a payoff.
**[inferred]**

## H.264 design question

Adding `VAProfileH264High` and VLD means parsing `VACodecBeginBufferH264`,
`VACodecSliceBufferH264` and `VABufTypeCodedVideoData` into an Annex-B byte stream. The real
blocker is initialization data: MediaCodec wants SPS/PPS as `csd-0`/`csd-1` in its format, while
VA-API delivers them as separate `VABufTypeCodecSpecificData` buffers. `video_decoder.cpp:156-162`
sets the format once at `DNX_VIDEO_OPEN`, so choose one before writing code:

- a new protocol message carrying CSD, or
- the driver caching the first SPS/PPS and prepending it to the first frame.

HEVC needs the same decision plus its own VLD params. AV1 needs a new protocol enum and a device
`video-av1` decoder (Android 14+); treat it separately. **[inferred]**

## Flatpak

Flatpak players have no VA driver because the extension build omits it and the socket lives in
the sandbox-private `/tmp`. See [Flatpak](flatpak.md) before designing a video fix.

## Measure before code

See the [measurement checklist](measurement.md). At minimum:

```sh
sudo apt install libva-utils mpv
vainfo
mpv --hwdec=vaapi --msg-level=vd=v <vp9.webm>   # expect "Using hardware decoding (vaapi)"
mpv --hwdec=vaapi --msg-level=vd=v <h264.mp4>   # expect software today
```

Then record `chrome://media-internals` for AV1 and VP9 YouTube, dropped frames and CPU. Do not
add H.264 or AV1 code until that data exists.
