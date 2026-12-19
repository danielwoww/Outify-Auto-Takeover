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

    const val ARG_DEVICE_ID = "device_id"
    const val EXTRA_RESULT = "result"
    const val EXTRA_DEVICES_JSON = "devices_json"
    const val EXTRA_ERROR = "error"

    /** Package prefix of the Outify mods (Karaoke, Nightcore, ...). */
    const val MOD_PACKAGE_PREFIX = "io.github.danielwoww.outify."
}
