# Video decoding

Which codecs can use hardware, where the paths stop, and what must be measured first.
Claims are marked **[code]**, **[device]** or **[inferred]**.

## What the VA-API driver exposes

`guest/va/droidnux_drv_video.c` advertises exactly one profile and one entry point:

- `441` `static const VAProfile profiles[] = {VAProfileVP9Profile0};`
- `457-463` `VAEntrypointVLD` only.
- `745` `context->codec = profile == VAProfileVP9Profile0 ? DNX_VIDEO_VP9 : 0`.
- `400-437` `vp9_end_picture()` forwards the VP9 bitstream; hidden frames are synthesized.
- Surfaces are NV12/YUV420 linear, max 8192, no imported memory (`537-578`).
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
| VP9 | Hardware (only profile) | Software by preference | Hardware only if the VA driver reaches the sandbox | No VA driver today |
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
`DesktopEnvironment.kt:609-611`: VA-API decoding through the app costs Firefox more CPU than
software because it reimports every frame, so it stays off (the cited `PLAN.md` is missing from
the tree). Firefox renders WebRender on the GPU but decodes on the CPU and installs
`libavcodec61` for that (`DesktopEnvironment.kt:206-207`). Keep the preference until an A/B
measurement shows otherwise; copy the reason into the prefs file. **[code]**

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
