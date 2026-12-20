package io.github.danielwoww.outify.switcher

import org.json.JSONObject

/** An installed Outify mod, which may be asleep. */
data class Mod(
    val packageName: String,
    val serviceClass: String,
    val label: String,
)

data class ConnectDevice(
    val id: String,
    val name: String,
    val type: String,
    val isActive: Boolean,
    val isRestricted: Boolean,
)

data class Roster(
    val devices: List<ConnectDevice>,
    val localDeviceId: String?,
    val activeDeviceId: String?,
    val isPlaying: Boolean,
)

/** What the browse list shows, in order. */
sealed interface Target {
    val title: String

    data class OfMod(val mod: Mod, val isActive: Boolean) : Target {
        override val title get() = mod.label
    }

    /**
     * [isThisPhone]: the Spotify app on this phone. Spotify names it after the phone
     * ("realme GT 7") for other devices and "Android Auto" only in its own picker.
     */
    data class OfDevice(val device: ConnectDevice, val isThisPhone: Boolean = false) : Target {
        override val title get() = if (isThisPhone) THIS_PHONE_TITLE else device.name
    }
}

/** Parses the roster JSON the mods return (their `DevicesResponse`). */
fun parseRoster(json: String): Roster {
    val root = JSONObject(json)
    val list = root.optJSONArray("devices")
    val devices = buildList {
        if (list != null) for (i in 0 until list.length()) {
            val d = list.getJSONObject(i)
            val id = d.optString("id").takeIf { it.isNotBlank() && !d.isNull("id") } ?: continue
            add(
                ConnectDevice(
                    id = id,
                    name = d.optString("name", id),
                    type = d.optString("type", ""),
                    isActive = d.optBoolean("is_active", false),
                    isRestricted = d.optBoolean("is_restricted", false),
                )
            )
        }
    }
    return Roster(
        devices = devices,
        localDeviceId = root.optString("local_device_id").takeIf { it.isNotBlank() && !root.isNull("local_device_id") },
        activeDeviceId = root.optString("active_device_id").takeIf { it.isNotBlank() && !root.isNull("active_device_id") },
        isPlaying = root.optBoolean("is_playing", false),
    )
}

/**
 * Mods first (they can be woken even when they are not in the roster), then the
 * other Connect devices. A roster entry that is a mod's own device is folded into
 * that mod: the asking mod's device by id, the others by their app name, which is
 * also their default Connect device name. Devices Spotify restricts stay in the list,
 * last, so a device never silently goes missing; their item says why a switch may fail.
 */
fun buildTargets(mods: List<Mod>, askedMod: Mod?, roster: Roster?, phoneName: String? = null): List<Target> {
    val activeId = roster?.activeDeviceId ?: roster?.devices?.firstOrNull { it.isActive }?.id
    val modDeviceIds = mutableMapOf<String, String>() // device id -> mod package
    roster?.devices?.forEach { device ->
        val mod = when {
            askedMod != null && device.id == roster.localDeviceId -> askedMod
            else -> mods.firstOrNull { it.label.equals(device.name, ignoreCase = true) }
        }
        if (mod != null) modDeviceIds[device.id] = mod.packageName
    }
    val activeModPackage = activeId?.let { modDeviceIds[it] }

    val modTargets = mods.map { Target.OfMod(it, isActive = it.packageName == activeModPackage) }
    val deviceTargets = roster?.devices.orEmpty()
        .filter { it.id !in modDeviceIds }
        .map { Target.OfDevice(it, isThisPhone = it.isPhone(phoneName)) }
        .sortedWith(compareBy({ it.device.isRestricted }, { !it.isThisPhone }))
    return modTargets + deviceTargets
}

const val THIS_PHONE_TITLE = "Spotify app (this phone)"

/** The Spotify app registers under the phone's device name (Settings.Global.DEVICE_NAME). */
private fun ConnectDevice.isPhone(phoneName: String?) =
    !phoneName.isNullOrBlank() && type.equals("Smartphone", ignoreCase = true) &&
        name.trim().equals(phoneName.trim(), ignoreCase = true)

/** A playlist in the mod's library; [image] is a cover URL. */
data class LibraryPlaylist(val uri: String, val name: String, val image: String?)

/** Parses the mods' `GET_PLAYLISTS` JSON, skipping entries without a uri. */
fun parsePlaylists(json: String): List<LibraryPlaylist> {
    val array = org.json.JSONArray(json)
    return (0 until array.length()).mapNotNull { i ->
        val o = array.getJSONObject(i)
        val uri = o.optString("uri").takeIf { it.isNotBlank() } ?: return@mapNotNull null
        LibraryPlaylist(
            uri = uri,
            name = o.optString("name").takeIf { it.isNotBlank() } ?: uri,
            image = o.optString("image").takeIf { it.isNotBlank() && !o.isNull("image") },
        )
    }
}

/** Media ids used in the browse tree. */
object MediaIds {
    const val ROOT = "root"
    const val DEVICES = "devices"

    /** Root for Android Auto's media card ("suggested" root hint): the devices, without a tab. */
    const val SUGGESTED_ROOT = "suggested"
    const val PLAYLISTS = "playlists"
    private const val CONTEXT = "context:"
    private const val MOD = "mod:"
    private const val DEVICE = "device:"

    fun of(target: Target) = when (target) {
        is Target.OfMod -> MOD + target.mod.packageName
        is Target.OfDevice -> DEVICE + target.device.id
    }

    fun modPackage(mediaId: String) = mediaId.takeIf { it.startsWith(MOD) }?.removePrefix(MOD)
    fun deviceId(mediaId: String) = mediaId.takeIf { it.startsWith(DEVICE) }?.removePrefix(DEVICE)
    fun ofContext(uri: String) = CONTEXT + uri
    fun contextUri(mediaId: String) = mediaId.takeIf { it.startsWith(CONTEXT) }?.removePrefix(CONTEXT)
}
