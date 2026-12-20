# Outify Auto Takeover

A separate Android app, and the only one you pick in Android Auto, that switches Spotify playback
between Spotify Connect devices: the Outify mods (Karaoke, Nightcore) and anything else in the list
(the Spotify app, speakers). It wakes a mod that isn't running and lets it take playback over.

## Why a separate app
- With the takeover built into each mod, Android Auto would show every mod as its own player.
- One app gives one player screen that steers whichever device is playing.

## What we know (from the code and from testing)
- A mod starts its Connect device as soon as its process starts (`OutifyApplication.onCreate` → `SpircController.start()`).
  Connecting to its exported media session (`PlaybackService`) from another app starts that process, which is how it gets woken.
- Picking a sleeping mod in another device picker fails: the mod's Connect device only exists while its process runs.
- Picking the Karaoke device from the Nightcore picker failed with
  `Connect transfer failed: librespot error: invalid state: there's no active playback to transfer`.
  A transfer needs an active Spotify session. When nothing is playing, the target has to *load* something (last context / liked songs) instead of transferring.
- The mods already have the pieces: device roster (`SpClient.getDevices()`), transfer to any device
  (`SpClient.transferPlaybackDevice`) and pull-to-self (`Spirc.transfer()`). They have no Web API fallback by design.

## Status
**Tested on the phone (realme, Android 16) on 2026-12-19, from the app's test page:**
- Switching between the Spotify devices and the Karaoke mod works cleanly.
- It also works with the Karaoke mod closed in the background: the switch wakes it.

**Released 2026-12-19:** Outify Switch 1.0.0 (this repo, now public), Karaoke 2.1.0-karaoke.2 (#1, #2), Nightcore 2.1.0-nightcore.5 (#3, #4).
Both mods have the switcher commands and no `MediaBrowserService` action (hidden from Android Auto).
**Speed fix:** librespot blocked its Connect command loop while awaiting its own take-over transfer request, so Spotify's
transfer came through only after a ~3 s timeout (410 Gone). Fixed in danielwoww/librespot (871b445 Karaoke branch,
c767a10 Nightcore branch); upstream librespot-org and iTomKo/librespot still have it. Measured Nightcore → Karaoke:
done after 0.9 s (was 6.6 s) when running, 2.9 s (was ~9 s) when closed.
Native libs: see the build notes in memory (cargo ndk needs real ASCII copies of rustup and the NDK, `C:\rustup-real`, `C:\ndk-ascii`).

**Tried in Android Auto on 2026-12-20 (car head unit via ZLINK, AA 18.2), 1.0.1–1.0.5:**
- AA only shows a sideloaded app in its launcher with AA developer setting *Unknown sources* on (it still lists the package under Version info).
- The split-screen media card shows the first root tab (Devices); AA never sent the `suggested` root hint (the `SUGGESTED_ROOT` path is kept but unused).
- A failed `onSetMediaItems` future made AA show "Could not load your selection": it now succeeds, and the players ignore the item.
- The phone's Spotify app is in the roster under the phone's name ("realme GT 7"); Spotify calls it "Android Auto" only in its own picker. Shown as "Spotify app (this phone)".
- Open: a transfer to the phone's Spotify app did nothing (no log then); 1.0.5 checks for 6 s that the target became active and logs the result.
- Open: AA's player list shows Outify Karaoke, Outify Nightcore and Spotify next to Outify Switch (the mods' sessions stay active while paused). Needs a mod-side fix.
- With nothing playing, a transfer is skipped (librespot can't transfer an empty session).

## How it works
**This app, Outify Switch** (`io.github.danielwoww.outify.switcher`, about 4 MB, no Spotify code or login of its own):
- **Android Auto browse list:** **Devices**, which shows the installed Outify mods (even when asleep) and then the other Spotify Connect devices.
  The list comes from the last used mod, which is woken to read it.
- **Tap a mod:** connects to its media session, which wakes it, then sends `TAKE_OVER`. The mod moves the current session (same track, position and queue) to itself.
  If nothing plays anywhere, it resumes its last played context, or liked songs.
- **Tap another device:** the last used mod moves playback there (`TRANSFER_TO`).
- **One player screen:** the player mirrors the connected mod's session. That session itself mirrors the Spotify app or speaker when one of those plays.
- **No second notification:** this app plays no audio itself, so the mod shows the only playback notification.

**The mod side** is `SwitcherBridge` + `TakeoverRunner`: merged in Karaoke (#1), PR open for Nightcore (#3).
The mod accepts `outify.switcher.TAKE_OVER`, `GET_DEVICES` and `TRANSFER_TO` only from the switcher's package.
After a take over it re-checks for 2.5 s and takes playback back once if Spotify grabs it.
The first version of the mod change is also kept as `mod-side/0001-switcher-commands-karaoke.patch`.

Build: `./gradlew :app:assembleDebug` (unset `ANDROID_HOME` if Gradle complains about two SDK paths).

## Testing on the phone
1. Install the Karaoke mod built from `feature/switcher-commands`, and `app/build/outputs/apk/debug/app-debug.apk` from this repo.
2. Android Auto may need *Unknown sources* (AA settings → tap Version 10× → ⋮ → Developer settings).
3. `adb logcat -s Switcher ModLink SwitcherBridge`
4. Cases, riskiest first:
   - **Karaoke force-stopped, screen off, Spotify app playing → tap Outify Karaoke in AA.** This tests waking.
     A mod woken by another app counts as a background app, and Android 12+ may refuse its foreground start
     (look for `foreground service start not allowed` in logcat). If it plays but stops after a while, that's the cause.
   - Spotify app playing → Outify Switch → Devices → Outify Karaoke: the same song continues on Karaoke.
   - Nothing playing, Karaoke closed → tap Outify Karaoke: Karaoke wakes and starts its last playback.
   - Karaoke playing → tap the phone's Spotify device: playback moves back.
   - The player screen shows the song and play/pause works for whichever device plays.
5. **Known gap: Android Auto will still list Karaoke and Nightcore next to Outify Switch.** That's probably
   because their manifests declare `android.media.browse.MediaBrowserService`, which Bluetooth and system media
   resumption also use. A test build of the mod without it would show whether the extra entries go away. Also watch whether
   AA's player jumps to the mod's own entry once the mod plays.

## History
The first attempt, the takeover built into the Karaoke mod, is on branch `mod-patch-karaoke`.
It is also on the local branch `feature/android-auto-takeover` in `C:\Projects\Karaokify`, which is not pushed.
Parts of it are reusable for step 2, such as `TakeoverRunner` (wait for ready → transfer → retry once if Spotify grabs it back).

## Reference code (on this PC, C:\Projects)
- Outify upstream: https://github.com/iTomKo/Outify
- Karaoke mod: C:\Projects\Karaokify — https://github.com/danielwoww/Outify-Karaoke-Mod
- Nightcore mod: C:\Projects\Outify-Nightcore-Mod — https://github.com/danielwoww/Outify-Nightcore-Mod
- Earlier Android Auto experiments: C:\Projects\AA
