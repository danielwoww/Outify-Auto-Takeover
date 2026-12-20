package io.github.danielwoww.outify.switcher

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionError
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The one media app picked in Android Auto. Lists the Outify mods and the other
 * Spotify Connect devices; picking one moves playback there, waking a mod if needed.
 */
@UnstableApi
class SwitcherService : MediaLibraryService() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val linkMutex = Mutex()
    private lateinit var session: MediaLibrarySession
    private lateinit var idlePlayer: IdlePlayer
    private var link: ModLink? = null

    /** Error per list item (media id), shown under that item until the next switch. */
    private val errors = mutableMapOf<String, String>()
    private var busyWith: String? = null

    private val prefs by lazy { getSharedPreferences("switcher", MODE_PRIVATE) }

    override fun onCreate() {
        super.onCreate()
        idlePlayer = IdlePlayer(getString(R.string.pick_device)) {
            // A tap on a device is followed by play; that switch is already running.
            if (busyWith != null) return@IdlePlayer
            scope.launch { lastMod()?.let { switchTo(MediaIds.of(Target.OfMod(it, false))) } }
        }
        session = MediaLibrarySession.Builder(this, idlePlayer, Callback())
            .setSessionActivity(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    /** The mod shows its own playback notification; this app plays nothing itself. */
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) = Unit

    override fun onDestroy() {
        link?.release()
        link = null
        session.release()
        idlePlayer.release()
        scope.cancel()
        super.onDestroy()
    }

    private fun lastMod(mods: List<Mod> = findMods(this)): Mod? =
        mods.firstOrNull { it.packageName == prefs.getString(KEY_LAST_MOD, null) } ?: mods.firstOrNull()

    /** Connects to [mod] (waking it) and shows its playback, reusing a live connection. */
    private suspend fun linkFor(mod: Mod): ModLink = linkMutex.withLock {
        link?.takeIf { it.mod.packageName == mod.packageName && it.controller.isConnected }?.let { return it }
        var created: ModLink? = null
        val fresh = ModLink.connect(this, mod) {
            // Back to the idle player, so Android Auto never controls a dead session.
            scope.launch {
                if (link != null && link === created) {
                    Log.i(TAG, "${mod.packageName} disconnected")
                    link = null
                    session.player = idlePlayer
                }
            }
        }
        created = fresh
        if (!fresh.supportsSwitcher) {
            fresh.release()
            throw IllegalStateException(getString(R.string.error_mod_outdated, mod.label))
        }
        val old = link
        session.player = MirrorPlayer(fresh.controller, mod.label)
        link = fresh
        old?.release()
        fresh
    }

    private suspend fun loadTargets(): List<Target> {
        val mods = findMods(this)
        val asked = lastMod(mods) ?: return emptyList()
        val roster = try {
            val extras = linkFor(asked).send(Protocol.GET_DEVICES).getOrThrow()
            errors.remove(MediaIds.of(Target.OfMod(asked, false)))
            extras.getString(Protocol.EXTRA_DEVICES_JSON)
                ?.also { Log.i(TAG, "roster from ${asked.packageName}: $it") }
                ?.let(::parseRoster)
        } catch (e: Exception) {
            Log.w(TAG, "device list from ${asked.packageName} failed", e)
            errors[MediaIds.of(Target.OfMod(asked, false))] = e.message ?: e.javaClass.simpleName
            null
        }
        val phoneName = runCatching {
            android.provider.Settings.Global.getString(contentResolver, android.provider.Settings.Global.DEVICE_NAME)
        }.getOrNull()
        return buildTargets(mods, asked, roster, phoneName)
    }

    private suspend fun roster(link: ModLink): Roster? = runCatching {
        link.send(Protocol.GET_DEVICES).getOrThrow().getString(Protocol.EXTRA_DEVICES_JSON)?.let(::parseRoster)
    }.onFailure { Log.w(TAG, "device list failed", it) }.getOrNull()

    /** The last recently played list, so the side panel shows it at once; refreshed on every load. */
    @Volatile private var recentCache: List<LibraryPlaylist>? = null

    /**
     * Spotify's recently played playlists and albums, from the last used mod, for the
     * Devices tab (the one the side panel shows). Empty when the mod is too old or slow.
     */
    private suspend fun loadRecent(): List<LibraryPlaylist> {
        val mod = lastMod() ?: return emptyList()
        val fresh = withTimeoutOrNull(RECENT_TIMEOUT_MS) {
            runCatching {
                val link = linkFor(mod)
                if (!link.supports(Protocol.GET_RECENT)) return@runCatching emptyList()
                link.send(Protocol.GET_RECENT).getOrThrow()
                    .getString(Protocol.EXTRA_RECENT_JSON)?.let(::parsePlaylists).orEmpty()
            }.onFailure { Log.w(TAG, "recent from ${mod.packageName} failed", it) }.getOrNull()
        }
        if (fresh != null) recentCache = fresh.take(RECENT_COUNT)
        Log.i(TAG, "recent from ${mod.packageName}: ${fresh?.size ?: "timed out"}")
        return recentCache.orEmpty()
    }

    /** Liked songs and the library's playlists, read from the last used mod. */
    private suspend fun loadPlaylists(): List<MediaItem> {
        val mod = lastMod() ?: return listOf(message(getString(R.string.error_no_mods)))
        val playlists = try {
            val link = linkFor(mod)
            if (!link.supports(Protocol.GET_PLAYLISTS)) {
                return listOf(message(getString(R.string.error_mod_no_playlists, mod.label)))
            }
            link.send(Protocol.GET_PLAYLISTS).getOrThrow()
                .getString(Protocol.EXTRA_PLAYLISTS_JSON)?.let(::parsePlaylists).orEmpty()
        } catch (e: Exception) {
            Log.w(TAG, "playlists from ${mod.packageName} failed", e)
            return listOf(message(e.message ?: e.javaClass.simpleName))
        }
        Log.i(TAG, "playlists from ${mod.packageName}: ${playlists.size}, ${playlists.count { it.image != null }} with covers")
        val liked = LibraryPlaylist(Protocol.LIKED_URI, getString(R.string.liked_songs), null)
        return (listOf(liked) + playlists).map { it.toMediaItem() }
    }

    private fun LibraryPlaylist.toMediaItem(group: String? = null): MediaItem {
        val id = MediaIds.ofContext(uri)
        val subtitle = when {
            busyWith == id -> getString(R.string.status_starting)
            errors[id] != null -> errors[id]
            else -> null
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(name)
                    .setSubtitle(subtitle)
                    .setArtworkUri(image?.let { ArtProvider.uriFor(this@SwitcherService, it) })
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .setExtras(group?.let(::groupExtras))
                    .build()
            )
            .build()
    }

    /** A line of text in a list (an error or a hint), which does nothing when tapped. */
    private fun message(text: String) = MediaItem.Builder()
        .setMediaId("message:" + text.hashCode())
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(text)
                .setIsPlayable(false)
                .setIsBrowsable(false)
                .build()
        )
        .build()

    private suspend fun switchTo(mediaId: String) {
        val mods = findMods(this)
        busyWith = mediaId
        errors.clear()
        refreshList()
        try {
            val modPackage = MediaIds.modPackage(mediaId)
            val deviceId = MediaIds.deviceId(mediaId)
            val contextUri = MediaIds.contextUri(mediaId)
            when {
                // A playlist plays on the last used mod, which takes playback over if needed.
                contextUri != null -> {
                    val mod = lastMod(mods) ?: throw IllegalStateException(getString(R.string.error_no_mods))
                    val link = linkFor(mod)
                    if (!link.supports(Protocol.PLAY_CONTEXT)) {
                        throw IllegalStateException(getString(R.string.error_mod_no_playlists, mod.label))
                    }
                    link.send(
                        Protocol.PLAY_CONTEXT,
                        Bundle().apply { putString(Protocol.ARG_CONTEXT_URI, contextUri) },
                    ).getOrThrow()
                    Log.i(TAG, "${mod.label} plays $contextUri")
                }

                modPackage != null -> {
                    val mod = mods.firstOrNull { it.packageName == modPackage }
                        ?: throw IllegalStateException(getString(R.string.error_mod_missing))
                    // Before linking: the list refresh above reads the device list from the
                    // last mod, and must not link (and mirror) the previous mod meanwhile.
                    prefs.edit().putString(KEY_LAST_MOD, mod.packageName).apply()
                    val result = linkFor(mod).send(Protocol.TAKE_OVER).getOrThrow()
                    Log.i(TAG, "${mod.label}: ${result.getString(Protocol.EXTRA_RESULT)}")
                }

                deviceId != null -> {
                    val mod = lastMod(mods) ?: throw IllegalStateException(getString(R.string.error_no_mods))
                    val link = linkFor(mod)
                    // A transfer moves what plays; with nothing playing there is nothing to move.
                    if (roster(link)?.isPlaying == false) {
                        Log.i(TAG, "transfer to $deviceId skipped: nothing is playing")
                        errors[mediaId] = getString(R.string.status_nothing_playing)
                        return
                    }
                    link.send(
                        Protocol.TRANSFER_TO,
                        Bundle().apply { putString(Protocol.ARG_DEVICE_ID, deviceId) },
                    ).getOrThrow()
                    // Spotify accepting the command doesn't mean the device took playback
                    // (an idle Spotify app may ignore it). Check that it did.
                    val tookOver = withTimeoutOrNull(TRANSFER_CHECK_MS) {
                        while (roster(link)?.activeDeviceId != deviceId) delay(500)
                        true
                    } ?: false
                    Log.i(TAG, "transfer to $deviceId via ${mod.packageName}: tookOver=$tookOver")
                    if (!tookOver) errors[mediaId] = getString(R.string.status_did_not_take_over)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "switch to $mediaId failed", e)
            errors[mediaId] = e.message ?: e.javaClass.simpleName
        } finally {
            busyWith = null
            refreshList()
        }
    }

    private fun refreshList() {
        session.notifyChildrenChanged(MediaIds.DEVICES, Int.MAX_VALUE, null)
        session.notifyChildrenChanged(MediaIds.SUGGESTED_ROOT, Int.MAX_VALUE, null)
        session.notifyChildrenChanged(MediaIds.PLAYLISTS, Int.MAX_VALUE, null)
    }

    /** Android Auto puts consecutive items with the same group title under one heading. */
    private fun groupExtras(title: String) = Bundle().apply { putString(GROUP_TITLE_HINT, title) }

    private fun Target.toMediaItem(group: String? = null): MediaItem {
        val id = MediaIds.of(this)
        val subtitle = when {
            busyWith == id -> getString(R.string.status_switching)
            this is Target.OfMod && isActive -> getString(R.string.status_playing_here)
            this is Target.OfDevice && device.isActive -> getString(R.string.status_playing_here)
            errors[id] != null -> errors[id]
            this is Target.OfDevice && device.isRestricted -> getString(R.string.status_restricted)
            this is Target.OfMod -> getString(R.string.status_tap_mod)
            else -> getString(R.string.status_tap_device)
        }
        return MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(group?.let(::groupExtras))
                    .build()
            )
            .build()
    }

    private fun folder(id: String, title: String) = MediaItem.Builder()
        .setMediaId(id)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setIsPlayable(false)
                .setIsBrowsable(true)
                .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                .build()
        )
        .build()

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            Log.i(
                TAG,
                "root for ${browser.packageName}: suggested=${params?.isSuggested} recent=${params?.isRecent} " +
                    "extras=${params?.extras?.keySet()}",
            )
            // Android Auto's media card (next to the map) asks for a "suggested" root and
            // shows its playable children; give it the devices directly.
            val id = if (params?.isSuggested == true) MediaIds.SUGGESTED_ROOT else MediaIds.ROOT
            return Futures.immediateFuture(LibraryResult.ofItem(folder(id, getString(R.string.app_name)), params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = when (parentId.also {
            Log.i(TAG, "children of $it for ${browser.packageName}")
        }) {
            // Android Auto shows only browsable items at the root, as tabs.
            MediaIds.ROOT -> Futures.immediateFuture(
                LibraryResult.ofItemList(
                    listOf(
                        folder(MediaIds.DEVICES, getString(R.string.devices)),
                        folder(MediaIds.PLAYLISTS, getString(R.string.playlists)),
                    ),
                    params,
                )
            )

            MediaIds.PLAYLISTS -> scope.future {
                LibraryResult.ofItemList(loadPlaylists(), params)
            }

            MediaIds.DEVICES, MediaIds.SUGGESTED_ROOT -> scope.future {
                // Devices, then the recently played playlists. Android Auto's side panel ("For you")
                // shows only the devices from this list, whatever the order or media type.
                val targets = loadTargets()
                val recent = loadRecent()
                val devicesTitle = getString(R.string.devices)
                val recentTitle = getString(R.string.recent)
                LibraryResult.ofItemList(
                    targets.map { it.toMediaItem(devicesTitle.takeIf { recent.isNotEmpty() }) } +
                        recent.map { it.toMediaItem(recentTitle) },
                    params,
                )
            }

            else -> Futures.immediateFuture(LibraryResult.ofError(SessionError.ERROR_BAD_VALUE))
        }

        /**
         * A tap on a device: switch. The request succeeds, so Android Auto opens the player
         * instead of "Could not load your selection"; both players ignore the item itself,
         * so no queue is replaced. switchTo marks itself busy before this returns, which
         * keeps the play that follows from starting a second switch.
         */
        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            mediaItems.firstOrNull()?.mediaId?.let { id -> scope.launch { switchTo(id) } }
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(mediaItems, startIndex.coerceAtLeast(0), startPositionMs)
            )
        }

        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> {
            mediaItems.firstOrNull()?.mediaId?.let { id -> scope.launch { switchTo(id) } }
            return Futures.immediateFailedFuture(UnsupportedOperationException("switching, not queueing"))
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            isForPlayback: Boolean,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFailedFuture(UnsupportedOperationException("pick a device instead"))
    }

    companion object {
        private const val TAG = "Switcher"
        private const val KEY_LAST_MOD = "last_mod"
        private const val TRANSFER_CHECK_MS = 6_000L
        private const val RECENT_TIMEOUT_MS = 4_000L
        private const val RECENT_COUNT = 8
        private const val GROUP_TITLE_HINT = "android.media.browse.CONTENT_STYLE_GROUP_TITLE_HINT"
    }
}
