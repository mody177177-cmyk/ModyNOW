# ModyNOW v0.43

- Diagnostic counter fix: padev received/sent are comparable again (generic gamepad-state sends and edge resends counted separately as states=/rs=).
- Pointer capture only in keyboard/mouse mode with a physical keyboard/mouse; a connected controller is never treated as a mouse.
- Stats line 1 now shows inputmode, evage, cap and padev first so they cannot clip off-screen.
- Performance mode auto-on for tablet-sized displays.
