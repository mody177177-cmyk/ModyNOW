# ModyNOW v0.40

- Removed ALL input additions since v0.14: input watchdog, unbuffered dispatch, 4ms motion coalescing (back to upstream 16ms), reliable gamepad copy, immediate L2/R2 edges, repeat suppression, composite-pad mouse exclusion, mouse button bitmask, ESC pointer-capture/BACK/dedupe handling.
- Gamepad/input path is the upstream OpenNOW original again, exactly as in v0.14. Only diagnostic counters (padev/lastpad/padrate) remain.
- Hz selector and 185 Hz unlock unchanged.
