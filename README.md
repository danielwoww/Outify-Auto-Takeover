# Outify Auto Takeover — builder handoff

## Goal
When driving with Android Auto, Spotify grabs the active Spotify Connect device as soon as the car connects.
We want the Outify-based app (Karaoke mod / Nightcore mod) to take playback over from the Android Auto player list,
without touching the Spotify app.

## Approach (agreed)
1. The Outify mods already appear as a media app in Android Auto (MediaBrowserService / MediaSession).
2. Hook `onPlay` / `onPrepare` (and when the app is picked in Android Auto) in the media session callback.
3. On that hook:
   - `GET https://api.spotify.com/v1/me/player/devices`
   - find our own Outify device **by name** (never hardcode the device id — it changes per session)
   - `PUT https://api.spotify.com/v1/me/player` with `{"device_ids":[id],"play":true}`
   - Spotify may grab control back right after connect: retry the transfer once after ~2–3 s.
4. Add a browse item "Take over from Spotify" at the root of the media tree for when it's already playing elsewhere.
5. Needs Spotify Premium + scope `user-modify-playback-state` and `user-read-playback-state`.
   Check whether Outify's existing auth (librespot) can hand out a Web API token with those scopes; reuse it if so.

## Reference code (on this PC, C:\Projects)
- Outify (upstream, Spotify/librespot logic): https://github.com/iTomKo/Outify  (remote `upstream` in Karaokify)
- Karaoke mod: C:\Projects\Karaokify — https://github.com/danielwoww/Outify-Karaoke-Mod
- Nightcore mod: C:\Projects\Outify-Nightcore-Mod — https://github.com/danielwoww/Outify-Nightcore-Mod
- Earlier Android Auto experiments: C:\Projects\AA (aanext, spike, TESTING_*.md)

## First steps for the builder
- Find the MediaBrowserService / MediaSession code in Karaokify and how it registers with Android Auto.
- Find where Outify gets its Spotify token and device name.
- Implement the takeover in a way both mods can share (small module or patch).
- Test on phone + Android Auto (Desktop Head Unit is fine to start).

## GitHub
No remote yet. Create it yourself as a **private** repo:
`gh repo create danielwoww/Outify-Auto-Takeover --private --source . --push`

## Status (2026-12-19)
Built for the **Karaoke mod**. It is on the local branch `feature/android-auto-takeover` in `C:\Projects\Karaokify`, **not pushed**.
`assembleDebug` passes and the 8 unit tests pass. It has **not been tested on a phone or in Android Auto yet**: see `TESTING.md`.

What's in this repo:
- `patches/` — the full change against Karaokify `master` (`git am patches/*.patch`)
- `shared/cc/tomko/outify/auto/` — the two shared files (`TakeoverRunner.kt`, `AutoTakeover.kt`) plus the unit test
- `TESTING.md` — test cases for phone + Desktop Head Unit

### Findings that changed the plan
- **Android Auto listing.** The mods already show up in Android Auto (confirmed by the owner). The manifest had no
  `com.google.android.gms.car.application` entry, which is the documented way to declare a car media app. The patch adds it,
  with `res/xml/automotive_app_desc.xml`, to be safe on other AA versions. Sideloaded builds may need AA's *Unknown sources* setting.
- **No Web API calls.** The handoff planned `GET /v1/me/player/devices` + `PUT /v1/me/player`.
  The mods already run their own librespot Spotify Connect device, and `Spirc.transfer()` moves the session to it by its live device id.
  So no OAuth scopes, token or name lookup is needed. Outify deliberately has no Web API fallback (`ConnectDevicesClient`).
  This still needs Premium.
- **Browse-item taps never reached the app.** Media3 1.10.1 drops "play from media id" unless the player offers `COMMAND_SET_MEDIA_ITEM`.
  The patch adds that command with a no-op `handleSetMediaItems`. The queue is still owned by Connect.
- While Spotify plays elsewhere, the mod mirrors it as a remote, so AA's Play would normally just resume Spotify.

### What the patch does
1. **Take over from Spotify**: a folder at the top of the AA browse root (AA only shows browsable items there) holding a playable **Play here** item, and a session button (sync icon) shown while another device owns playback.
2. **Play from Android Auto** while another device owns playback and is paused: takes over instead of resuming that device.
   A Pause still pauses Spotify. There is a setting for this: *Settings → Playback → Take over from Android Auto* (on by default).
3. **Playback resumption from AA** (car start): restarts Connect, then takes over.
4. **Takeover sequence** (`TakeoverRunner`): wait for Connect to be ready → transfer → wait until active → play.
   After 2.5 s, if Spotify grabbed it back, transfer once more. That is at most 2 transfers per run, and overlapping requests are merged.

It does not trigger on AA merely binding or browsing (`onConnect` / `onGetLibraryRoot`), because AA can bind media apps without the user picking them.

### Next
- Test on a phone + DHU/car (`TESTING.md`), then push the branch and open a PR on Outify-Karaoke-Mod.
- Port to the Nightcore mod. The patch conflicts there in `Player.kt`, `MediaLibrarySessionCallback.kt` and `strings.xml`.
  Apply by hand, or with `git apply --3way` after a fetch.
  Nightcore's working tree is on `fix/playback-buffer-handling` with untracked files: use a separate worktree.
- Tapping normal tracks in the AA browse tree still does nothing (as before). That is a separate feature.
