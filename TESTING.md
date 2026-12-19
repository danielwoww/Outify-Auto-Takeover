# Testing the Android Auto takeover

Not yet tested on a phone or head unit. Unit tests cover the retry logic only
(`app/src/test/java/cc/tomko/outify/auto/TakeoverRunnerTest.kt`).

## Setup
1. Install the debug or release build of the mod with the patch on an Android phone (not the Quest).
2. Android Auto only lists apps that are not from the Play Store when **Unknown sources** is on:
   Android Auto settings → tap *Version* 10× → ⋮ → Developer settings → **Unknown sources**.
3. Optional, for testing at a desk: install the **Desktop Head Unit** (SDK Manager → SDK Tools →
   *Android Auto Desktop Head Unit Emulator*). On the phone: AA Developer settings → *Start head unit server*. Then:
   ```
   adb forward tcp:5277 tcp:5277
   %LOCALAPPDATA%\Android\Sdk\extras\google\auto\desktop-head-unit.exe
   ```
4. Watch the log: `adb logcat -s AutoTakeover OutifyPause`

## Cases
| # | Do this | Expect |
|---|---------|--------|
| 1 | Play something in the Spotify app, then connect to the car (or DHU) | The Outify mod shows up in AA's media app list |
| 2 | With Spotify playing, open the mod in AA and open **Take over from Spotify** (top of the browse list) and tap **Play here** | `takeover (take over browse item): TookOver(...)` in logcat. Audio moves to the mod |
| 3 | Spotify paused, mod selected in AA, press **Play** | `takeover (Android Auto play)`. The mod plays and Spotify does not resume itself |
| 4 | Spotify playing, mod selected in AA, press **Pause** | Spotify pauses. **No** takeover |
| 5 | Take over, then watch for 5 s | If Spotify grabs it back, logcat shows `TookOver(retried=true)` and the mod plays again |
| 6 | Spotify playing remotely: the session's custom action **Take over from Spotify** (sync icon) on the AA player screen and in the phone notification | Same as case 2 |
| 7 | Settings → Playback → turn off **Take over from Android Auto**, repeat case 3 | Play resumes Spotify, no takeover. Cases 2 and 6 still work (manual) |
| 8 | Start the car with the mod as last-used AA app | `takeover (Android Auto resumption)` once Connect is ready |

Debug builds log `connect from …`, `library root for … hints=…` and `children of …` under the `AutoTakeover` tag: send those lines from the first test.

Things to watch for: AA showing an error toast after the browse item (the request is failed on purpose so
the queue isn't replaced; legacy AA ignores it), and whether AA sends a play right after picking the app.
