# ModyNOW v0.31

- Fix: ESC key on a physical keyboard now reaches the game. Android reserves ESC to exit mouse pointer capture and swallowed it during mouse-look; ModyNOW now forwards ESC to the game and re-captures the mouse. Keyboards that report ESC as Back are handled too.
- Forced display rate: the Hz you select is now exact, not a cap. Select 90 and the panel is forced to 90 Hz with presents paced to 90; select 180 with FG 3x for 180 FPS on high-refresh tablets. The frame-rate vote now always requests the mode switch instead of seamless-only.
