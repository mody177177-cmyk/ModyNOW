# ModyNOW v0.36

- Rapid controller presses fixed: gamepad packets are state snapshots, so a press shorter than one host tick was invisible to the game and fast repeated clicks did nothing. Button edges are now latched (minimum 40 ms pressed, 25 ms gap) and sent in order; normal presses stay immediate.
- Held-button repeats no longer flood the input channel; digital L2/R2 edges are latched the same way.
- Diag overlay shows padev=received/sent so a screenshot proves every press was forwarded.
- Input watchdog no longer churns window focus every 2 seconds.
