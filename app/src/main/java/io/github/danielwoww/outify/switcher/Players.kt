package io.github.danielwoww.outify.switcher

import android.os.Looper
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Media3 drops browse-item taps (Android Auto's "play from media id") unless the
 * player offers COMMAND_SET_MEDIA_ITEM. Both players offer it; the session
 * callback handles those taps and never lets them replace a queue.
 */
private fun Player.Commands.withSetMediaItem(): Player.Commands =
    buildUpon().add(Player.COMMAND_SET_MEDIA_ITEM).build()

/** Shown before a mod is connected. Play takes over the last used mod. */
@UnstableApi
class IdlePlayer(
    private val title: String,
    private val onPlay: () -> Unit,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    override fun getState(): State = State.Builder()
        .setAvailableCommands(
            Player.Commands.Builder()
                .add(Player.COMMAND_PLAY_PAUSE)
                .add(Player.COMMAND_GET_CURRENT_MEDIA_ITEM)
                .add(Player.COMMAND_GET_METADATA)
                .build()
                .withSetMediaItem()
        )
        .setPlaybackState(Player.STATE_IDLE)
        .setPlaylistMetadata(MediaMetadata.Builder().setTitle(title).build())
        .build()

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) onPlay()
        return Futures.immediateVoidFuture()
    }

    override fun handleSetMediaItems(
        mediaItems: MutableList<MediaItem>,
        startIndex: Int,
        startPositionMs: Long,
    ): ListenableFuture<*> = Futures.immediateVoidFuture()
}

/**
 * Shows and controls the playback of one mod's session (which itself mirrors the
 * Spotify app or speaker when that device plays). Android Auto sees one player.
 */
@UnstableApi
class MirrorPlayer(player: Player, private val modLabel: String) : ForwardingPlayer(player) {

    /**
     * The mod's song info, with a subtitle "Artist · Karaoke" so Android Auto shows the artist
     * and which mod plays. Mods before karaoke.3 / nightcore.6 set a display title but no
     * subtitle, and Android then showed no artist at all.
     */
    override fun getMediaMetadata(): MediaMetadata {
        val metadata = super.getMediaMetadata()
        val modName = modLabel.removePrefix("Outify ").trim()
        val line = (metadata.subtitle ?: metadata.artist)?.toString()
            ?.let { if (it.endsWith(modName)) it else "$it · $modName" }
            ?: return metadata
        return metadata.buildUpon().setSubtitle(line).build()
    }

    // A MediaController reports false here, and MediaSession.setPlayer refuses such a player.
    // This session only relays the mod's own session to Android Auto, which is what we want.
    override fun canAdvertiseSession(): Boolean = true

    private val wrapped = mutableMapOf<Player.Listener, Player.Listener>()

    override fun getAvailableCommands(): Player.Commands = super.getAvailableCommands().withSetMediaItem()

    override fun isCommandAvailable(command: Int): Boolean =
        command == Player.COMMAND_SET_MEDIA_ITEM || super.isCommandAvailable(command)

    override fun addListener(listener: Player.Listener) {
        val forwarding = object : Player.Listener by listener {
            override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
                listener.onAvailableCommandsChanged(availableCommands.withSetMediaItem())
        }
        wrapped[listener] = forwarding
        super.addListener(forwarding)
    }

    override fun removeListener(listener: Player.Listener) {
        super.removeListener(wrapped.remove(listener) ?: listener)
    }

    // The queue belongs to Spotify Connect: never replace it from here.
    override fun setMediaItem(mediaItem: MediaItem) = Unit
    override fun setMediaItem(mediaItem: MediaItem, startPositionMs: Long) = Unit
    override fun setMediaItem(mediaItem: MediaItem, resetPosition: Boolean) = Unit
    override fun setMediaItems(mediaItems: MutableList<MediaItem>) = Unit
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, resetPosition: Boolean) = Unit
    override fun setMediaItems(mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long) = Unit
}
