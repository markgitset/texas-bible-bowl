# The live game's music

Played on the big screen by `GameMusic.kt`. Chosen by Mark and his kids.

| File | From | Licence | Changed |
|---|---|---|---|
| `lobby.mp3` | "Carefree", Kevin MacLeod, [incompetech.com](https://incompetech.com/music/royalty-free/music.html) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | loudness; two minutes of it, cut to repeat without a gap |
| `thinking.mp3` | "Local Forecast - Elevator", Kevin MacLeod, [incompetech.com](https://incompetech.com/music/royalty-free/music.html) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) | loudness; two and a half minutes of it, cut to repeat without a gap |
| `fanfare.mp3` | ["1-Ton Fanfare - Day 10"](https://opengameart.org/content/1-ton-fanfare-day-10), Zane Little Music | CC0 | loudness; the last five seconds |
| `drumroll.mp3` | built from ["An Interesting Snare Drum Sound"](https://opengameart.org/content/an-interesting-snare-drum-sound), Spring Spring | CC0 | many hits put together |

CC BY needs the credit where people can see it: it is on the page where a host sets a game up (`HostScreen.kt`). Change it
there too when a tune changes. The drumroll builds for two seconds, as long as each place on the podium takes to appear
(`REVEAL_MS` in `GameRules.kt`).
