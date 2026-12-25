# ModyNOW v0.41

- Mouse hold-ADS + ESC fixes now only active in keyboard/mouse input mode (physical keyboard/mouse connected). Touch/controller: fixes off, upstream behavior. Diag: inputmode= kbmfix=on/off
- Physical controller (e.g. DualShock 4 Bluetooth) buttons/triggers routed through the virtual touch-button path internally, overlay hidden. Analog sticks/triggers preserved. Diag: padpath=touch
- Gamepad edge snapshot resend after 8/20 ms if unchanged (no latch) for Bluetooth report-rate / host sampling.
