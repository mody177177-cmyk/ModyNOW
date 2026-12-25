# ModyNOW v0.39

- Controller diag proof padev=93/64: analog L2/R2 key edges were counted but not sent (the motion axis was trusted to carry them; a rapid tap coalesces away in motion snapshots). L2/R2 edges now send immediately, mouse-assist intercepts count as sent, and repeats/unmapped keys no longer inflate the received counter — received must always equal sent.
- Double-click fix: gamepad state went only over the partially-reliable channel, so a lost button-UP packet left the host believing the button was still held and the second press was the same state (no edge) until keepalive or another button. Button edges now also send a reliable copy, like mouse buttons already did. Analog motion stays partially reliable. No latch/protection.
