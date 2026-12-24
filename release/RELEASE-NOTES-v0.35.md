# ModyNOW v0.35

- Input fix after v0.34 unlock: Refresh unlock now writes min_refresh_rate=60 (peak + lock only) instead of pinning min to the selected Hz, which coincided with dead touchscreen and gamepad on RedMagic tablets. Tap Unlock again once after updating so the new values are written.
- Window refresh pin no longer churns: pin reflection is attempted once per rate (a failure no longer rewrites window attributes forever), window min pin is 60, and the panel-switch retry is a single chain.
- Input watchdog: while streaming with no panel open, input routing to the game is re-asserted every 2 seconds (diag wd= counter).
- Sustain 180: performance mode auto-enables above 120 Hz selected or at FG 3x (diag perf=on). Pacing park capped at half the present spacing (at 185 Hz wait <= ~2.7 ms instead of ~4.9 ms), presents spaced at panel rate when selected Hz exceeds the generated rate, 3x present cap 1920, fewer diag/luma probes, second generated frame skipped only when truly behind.
