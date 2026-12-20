package io.github.danielwoww.outify.switcher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DevicesTest {
    private val karaoke = Mod("io.github.danielwoww.outify.karaoke", "cc.tomko.outify.services.PlaybackService", "Outify Karaoke")
    private val nightcore = Mod("io.github.danielwoww.outify.nightcore", "cc.tomko.outify.services.PlaybackService", "Outify Nightcore")

    private val json = """
        {"devices":[
          {"id":"k1","is_active":false,"is_private_session":false,"is_restricted":false,"name":"My karaoke","type":"Smartphone","volume_percent":50,"supports_volume":true},
          {"id":"sp","is_active":true,"is_private_session":false,"is_restricted":false,"name":"Pixel","type":"Smartphone","volume_percent":null,"supports_volume":true},
          {"id":"n1","is_active":false,"is_private_session":false,"is_restricted":false,"name":"outify nightcore","type":"Smartphone","volume_percent":50,"supports_volume":true},
          {"id":"hidden","is_active":false,"is_private_session":false,"is_restricted":true,"name":"TV","type":"TV","volume_percent":null,"supports_volume":false},
          {"id":null,"is_active":false,"is_private_session":false,"is_restricted":false,"name":"No id","type":"Speaker","volume_percent":null,"supports_volume":false}
        ],
        "local_device_id":"k1","active_device_id":"sp","is_playing":true,
        "session":{"account_id":"a","session_id":"s"}}
    """.trimIndent()

    @Test
    fun `parses the mods' roster and skips devices without an id`() {
        val roster = parseRoster(json)

        assertEquals(listOf("k1", "sp", "n1", "hidden"), roster.devices.map { it.id })
        assertEquals("k1", roster.localDeviceId)
        assertEquals("sp", roster.activeDeviceId)
        assertTrue(roster.isPlaying)
    }

    @Test
    fun `folds mod devices into the mods and lists the other devices after them`() {
        val targets = buildTargets(listOf(karaoke, nightcore), karaoke, parseRoster(json))

        assertEquals(listOf("Outify Karaoke", "Outify Nightcore", "Pixel", "TV"), targets.map { it.title })
        assertTrue(targets[2] is Target.OfDevice)
        assertTrue((targets[3] as Target.OfDevice).device.isRestricted)
    }

    @Test
    fun `labels this phone's Spotify app and lists it right after the mods`() {
        val roster = parseRoster(json.replace("\"name\":\"TV\",\"type\":\"TV\"", "\"name\":\"TV\",\"type\":\"TV\"")
            .replace("\"is_restricted\":true,\"name\":\"TV\"", "\"is_restricted\":false,\"name\":\"TV\""))
        val targets = buildTargets(listOf(karaoke, nightcore), karaoke, roster, phoneName = "pixel")

        assertEquals(listOf("Outify Karaoke", "Outify Nightcore", THIS_PHONE_TITLE, "TV"), targets.map { it.title })
        assertTrue((targets[2] as Target.OfDevice).isThisPhone)
    }

    @Test
    fun `marks the mod that is playing`() {
        val roster = parseRoster(json.replace("\"active_device_id\":\"sp\"", "\"active_device_id\":\"n1\""))
        val targets = buildTargets(listOf(karaoke, nightcore), karaoke, roster)

        assertFalse((targets[0] as Target.OfMod).isActive)
        assertTrue((targets[1] as Target.OfMod).isActive)
    }

    @Test
    fun `still lists sleeping mods when no roster could be read`() {
        val targets = buildTargets(listOf(karaoke, nightcore), karaoke, roster = null)

        assertEquals(2, targets.size)
        assertTrue(targets.all { it is Target.OfMod })
    }

    @Test
    fun `parses playlists and skips entries without a uri`() {
        val playlists = parsePlaylists(
            """[{"uri":"spotify:playlist:a","name":"Road","image":"https://i.scdn.co/image/x"},
                {"uri":"spotify:playlist:b","name":"","image":null},{"name":"No uri"}]"""
        )
        assertEquals(listOf("Road", "spotify:playlist:b"), playlists.map { it.name })
        assertNull(playlists[1].image)
        assertEquals("spotify:playlist:a", MediaIds.contextUri(MediaIds.ofContext("spotify:playlist:a")))
    }

    @Test
    fun `media ids round trip`() {
        val mod = MediaIds.of(Target.OfMod(karaoke, false))
        assertEquals(karaoke.packageName, MediaIds.modPackage(mod))
        assertNull(MediaIds.deviceId(mod))
        assertEquals("sp", MediaIds.deviceId("device:sp"))
    }
}
