# ModyNOW PC (Windows)

Fork of OpenNOW Desktop (Qt + Rust, MIT, OpenCloudGaming/OpenNOW @ 6099270).
Rebranded ModyNOW: name, icon, warm black/silver, Discord https://discord.gg/uBWfCFhQnF,
TikTok @modytherealgoat, support via Discord. Upstream analytics endpoint disabled.
Update check points at github.com/mody177177-cmyk/ModyNOW releases
(asset pattern ModyNOW-PC-v49.zip / ModyNOW-PC-v49-setup.exe).
Frame generation: upstream motion interpolator 2x/3x/4x (experimental, in settings).
No NVIDIA tier/session limit bypass, no aimbot. Own GeForce NOW account required.
Build: GitHub Actions workflow `.github/workflows/modynow-pc.yml` (windows-2022),
clones upstream pinned, applies `pc/modynow-rebrand.patch`, builds ZIP + setup.exe.
Unsigned build: Windows SmartScreen warning possible.
