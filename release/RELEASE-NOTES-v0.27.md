# ModyNOW v0.27

- Tablet / high-refresh fix: frame pacing now adapts to the measured
  display interval (120/144/165/185 Hz) and never lets the spacing hold
  starve the source stream (RedMagic tablet: source 48/displayed 97
  with an idle GPU before this fix).
- New Performance mode (Settings + in-game panel, default off/balanced):
  full frame-generation quality, no quality downscaling, uncapped
  present buffer and a sustained-performance hint for strong devices
  like gaming tablets. Uses more battery and heat.
- Stats diag line shows perf=on/off.
- ZeroFG Vulkan frame generation remains the default engine (2x / 3x).

Download `ModyNOW-v27.apk` below and install it. Android 7.0+, arm64.

Unofficial client, not affiliated with NVIDIA. Your GeForce NOW membership
limits (queues, ads, session length, caps) remain unchanged.
