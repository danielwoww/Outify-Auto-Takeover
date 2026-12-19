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

## Plan
1. **This app**: a Media3 `MediaLibraryService` declared for Android Auto.
   - Browse root: **Devices**. It lists the Connect devices plus the installed Outify mods, including sleeping ones,
     found by package query.
   - Tap a mod: bind its media session (wakes it) → send `take_over_playback` → the mod waits for Connect, then transfers to itself.
     If there's nothing to transfer, it loads and plays.
   - Tap another device: ask an awake mod to transfer playback there.
   - The player screen mirrors the session of the mod that's playing (forwards play/pause/next/prev and metadata).
2. **Small change in each mod**: accept custom commands from this app only (check the caller package/signature):
   `take_over_playback`, `get_devices`, `transfer_to(deviceId)`. No Android Auto UI in the mods.
3. Open question: whether the mods can be hidden from Android Auto while still offering media controls to the system and Bluetooth.
   To be checked in the car.

Device list source (to confirm): from the mods (recommended, no Spotify developer app) or from the Spotify Web API (needs its own developer app and login).

## History
The first attempt, the takeover built into the Karaoke mod, is on branch `mod-patch-karaoke`.
It is also on the local branch `feature/android-auto-takeover` in `C:\Projects\Karaokify`, which is not pushed.
Parts of it are reusable for step 2, such as `TakeoverRunner` (wait for ready → transfer → retry once if Spotify grabs it back).

## Reference code (on this PC, C:\Projects)
- Outify upstream: https://github.com/iTomKo/Outify
- Karaoke mod: C:\Projects\Karaokify — https://github.com/danielwoww/Outify-Karaoke-Mod
- Nightcore mod: C:\Projects\Outify-Nightcore-Mod — https://github.com/danielwoww/Outify-Nightcore-Mod
- Earlier Android Auto experiments: C:\Projects\AA
