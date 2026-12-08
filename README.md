# Game Tracker for Light Phone III

An all-in-one tabletop life counter, board-game scoreboard, game clock, and dice roller built for distraction-free, face-to-face game nights on the Light Phone III (`com.setholson.gametracker`, v1.6.1).

## What It Can Do
- **MTG Commander & Standard Life Counter** — 2-to-4 player tabletop layout with **180° rotated top-row panels** so players sitting across the table read right-side up. Track life totals (tap or hold `−/+`), **Commander Damage**, **Poison**, **Energy**, **Commander Tax**, **Monarch**, and **City's Blessing**, with a center control strip for `Undo`, `Roll`, `Reset`, and `Home`.
- **Board & Card Game Scoreboards** — Ready-to-play presets for **Catan** (with `LEAD` indicator, `Road +2` & `Army +2` toggle pills, and an inline `Roll 2d6 / +Log` Dice Bar), **Wingspan**, **Ticket to Ride**, **Hearts**, **Spades**, **Uno**, **Golf**, and custom multi-player scoreboards with fast `−5 / −1 / +1 / +5 / ±N` scoring controls.
- **Mood Swings (2-Player Tabletop)** — 180° rotated opposing counters with win pips and non-negative scores.
- **Game Clock** — Two-player chess & tabletop clock supporting standard, Fischer increment, and delay time controls.
- **Dice Roller & Coin Flip** — Roll polyhedral dice (`d4`, `d6`, `d8`, `d10`, `d12`, `d20`, `2d6`, or custom combos) with a roll history log.
- **Pure-Black OLED Tabletop UI** — High-contrast, battery-friendly monochrome design built to sit quietly in the center of the table.

## Privacy & Permissions
- Runs locally on your device with no accounts, analytics, or ads.

## Building & Testing
```bash
./gradlew -DlightSdk.toolOnly=true :tool:lightSdkValidateDependencies :tool:testDebugUnitTest :tool:lintRelease :tool:assembleRelease
```

## Support
If this tool is helpful to you, you can support ongoing development on [Ko-fi](https://ko-fi.com/seth205189).
