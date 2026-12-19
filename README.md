# Outify Switch

Pick where Spotify plays, from Android Auto.

Outify Switch is one media app in Android Auto that lists your Spotify Connect devices: the
[Outify Karaoke Mod](https://github.com/danielwoww/Outify-Karaoke-Mod),
[Outify Nightcore Mod](https://github.com/danielwoww/Outify-Nightcore-Mod), the Spotify app and your speakers.
Tap one and playback moves there, keeping the song, the position and the queue.

- **Wakes the mods.** A mod doesn't have to be open. Tapping it starts it in the background and moves playback to it.
- **Keeps what plays.** Switching moves the current Spotify session. Only when nothing plays anywhere does a mod start your last playlist (or liked songs).
- **One player in the car.** The mods no longer show up in Android Auto themselves. Outify Switch shows what plays, on whichever device.
- **No login.** Outify Switch has no Spotify code of its own. It asks the mods, which are already logged in.

## Requirements
- Outify Karaoke Mod **2.1.0-karaoke.2** or Outify Nightcore Mod **2.1.0-nightcore.5** or newer, logged in.
  Older versions don't accept commands from Outify Switch.
- Spotify Premium (the mods need it).
- Android 8 or newer.

## Install
1. Download `Outify-Switch-<version>.apk` from [Releases](../../releases) and install it.
2. Android Auto only lists apps that aren't from the Play Store when *Unknown sources* is on:
   Android Auto settings → tap *Version* ten times → ⋮ → *Developer settings* → **Unknown sources**.
3. In the car, open **Outify Switch** → **Devices** and pick where to play.

Opening Outify Switch on the phone shows the same Devices list, so you can try it without a car.

## How it works
The mods run their own Spotify Connect device (librespot). Outify Switch connects to a mod's media session.
Connecting starts the mod if it was closed, and Outify Switch then sends it one of three commands:
`TAKE_OVER` (move playback to the mod), `GET_DEVICES` (the device list) or `TRANSFER_TO` (move playback to another device).
The mods accept these only from Outify Switch. See `SwitcherBridge` in the mods and `SwitcherService` here.

## Build
```
./gradlew :app:assembleDebug
```
For a signed release, set `ANDROID_KEYSTORE_FILE`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and
`ANDROID_KEY_PASSWORD`, then run `./gradlew :app:assembleRelease`.

## Status
Tested on a phone (Android 16): switching between the Spotify app and the Karaoke mod works both ways, also with the mod closed.
It hasn't been tested in a car yet. Please open an issue if something doesn't work there.
