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
