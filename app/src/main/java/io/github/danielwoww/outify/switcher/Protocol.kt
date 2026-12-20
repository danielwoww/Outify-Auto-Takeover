package io.github.danielwoww.outify.switcher

/**
 * Custom session commands the Outify mods accept from this app only.
 * Must match `SwitcherProtocol` in the mods (cc.tomko.outify.auto.SwitcherBridge).
 */
object Protocol {
    /** Move playback to the mod, keeping what plays; start the last playback if nothing plays. */
    const val TAKE_OVER = "outify.switcher.TAKE_OVER"

    /** Result extra [EXTRA_DEVICES_JSON]: the mod's Spotify Connect roster. */
    const val GET_DEVICES = "outify.switcher.GET_DEVICES"

    /** Arg [ARG_DEVICE_ID]: the mod moves playback to that Connect device. */
    const val TRANSFER_TO = "outify.switcher.TRANSFER_TO"

    /** Result extra [EXTRA_PLAYLISTS_JSON]: `[{uri, name, image}]`. Mods from 2026-12-20 on. */
    const val GET_PLAYLISTS = "outify.switcher.GET_PLAYLISTS"

    /** Arg [ARG_CONTEXT_URI]: the mod plays that playlist (or [LIKED_URI]) itself. */
    /** Result extra [EXTRA_RECENT_JSON]: recently played playlists and albums, `[{uri, name, image}]`. */
    const val GET_RECENT = "outify.switcher.GET_RECENT"

    const val EXTRA_RECENT_JSON = "recent_json"

    const val PLAY_CONTEXT = "outify.switcher.PLAY_CONTEXT"

    const val LIKED_URI = "outify:liked"

    const val ARG_DEVICE_ID = "device_id"
    const val ARG_CONTEXT_URI = "context_uri"
    const val EXTRA_PLAYLISTS_JSON = "playlists_json"
    const val EXTRA_RESULT = "result"
    const val EXTRA_DEVICES_JSON = "devices_json"
    const val EXTRA_ERROR = "error"

    /** Package prefix of the Outify mods (Karaoke, Nightcore, ...). */
    const val MOD_PACKAGE_PREFIX = "io.github.danielwoww.outify."
}
