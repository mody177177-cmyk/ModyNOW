# ModyNOW v0.38

- Rapid Bluetooth controller clicks: unbuffered joystick/gamepad dispatch (Android vsync-batched generic motion merged rapid pad reports), gamepad motion burst limiter 16 ms -> 4 ms. Button edges send immediately, no latch/protection.
- Composite Bluetooth pads advertising a mouse interface (e.g. DualSense touchpad) no longer count as an external mouse, so pointer capture/focus churn cannot trigger with only a controller connected.
- Diag overlay line 1 now shows padev=received/sent, lastpad=<button>:<age>ms, padrate=<events>/s and cap=on/off; diag text is no longer clipped.
