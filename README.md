# ModyNOW

Free GeForce NOW client for Android with on-device frame generation.

ModyNOW streams with your own GeForce NOW account and generates extra frames
on your phone, so a 60 FPS stream can be displayed at up to 120 FPS on a
120 Hz display. Everything runs on your device — there are no ModyNOW servers.

## Download

Get the latest APK from the [Releases](../../releases) page.
Install it like any other APK (you may need to allow installs from your
browser/files app). Android 7.0+ , arm64.

## Features

- Real GeForce NOW login, game library, search and favorites
- Server / region picker and queue display
- On-device frame generation (2x / 3x), ZeroFG Vulkan engine by default
- In-game settings panel: frame generation, stretched display, crosshair,
  stats overlay
- Performance mode for gaming tablets / high-refresh displays (auto-on above 120 Hz or at FG 3x)
- Hz selector (your panel's real rates) + 3x FG up to 180 displayed FPS
  (120-185 Hz pacing, full FG quality)
- Touch controls, physical controller, keyboard and mouse
- Warm black/silver UI, no account with us, no tracking by us

## Honest limits

- Frame generation adds about one source frame of latency and can show
  artifacts on fast motion and small text.
- Your GeForce NOW membership limits stay exactly as they are: free-tier
  queues, ads, session length and resolution/FPS caps are NVIDIA's and are
  not bypassed by this app.
- This is an unofficial client. Using unofficial clients can carry account
  risk; you use it at your own responsibility.

## Legal

ModyNOW is not affiliated with, endorsed by, or sponsored by NVIDIA.
GeForce NOW and NVIDIA are trademarks of NVIDIA Corporation. You need your
own GeForce NOW account; credentials go to NVIDIA / your provider only.

## Source and licenses

The app is based on [OpenNOW](https://github.com/OpenCloudGaming/OpenNOW)
(MIT License, see `LICENSE`). Frame generation uses
[ZeroFG](https://github.com/ZeroFGLabs/ZeroFG) 1.3 under the Apache License
2.0 (see `NOTICE`).

The frame-generation engine integration in the release builds is a closed
component: its source is not included in this repository. The rest of the
app source in `source/` is published under the MIT License. Building the
published source gives you the client without the closed FG component.

## Support

- Discord: https://discord.gg/uBWfCFhQnF
- TikTok: https://www.tiktok.com/@modytherealgoat
