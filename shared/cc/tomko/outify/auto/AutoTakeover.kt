package cc.tomko.outify.auto

import android.util.Log
import cc.tomko.outify.core.spirc.SpircWrapper
import cc.tomko.outify.data.repository.SettingsRepository
import cc.tomko.outify.playback.PlaybackStateHolder
import cc.tomko.outify.playback.model.PlaybackOwner
import cc.tomko.outify.playback.model.PlaybackState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.time.Duration

/**
 * Takes Spotify playback over from another Connect device (usually the Spotify
 * app on the same phone) when the user picks this app in Android Auto.
 *
 * Uses the app's own librespot Connect session, so it needs no Web API token or
 * device id lookup: Connect moves the session to this device by its live id.
 */
@Singleton
class AutoTakeover @Inject constructor(
    private val spirc: SpircWrapper,
    private val playbackStateHolder: PlaybackStateHolder,
    settings: SettingsRepository,
) {
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())

    /** "Take over when playing from Android Auto" setting. */
    val enabled: StateFlow<Boolean> =
        settings.androidAutoTakeover.stateIn(scope, SharingStarted.Eagerly, true)

    private val runner = TakeoverRunner(object : TakeoverPort {
        override suspend fun awaitReady(timeout: Duration): Boolean =
            spirc.isUsable || withTimeoutOrNull(timeout) { spirc.isUsableFlow.first { it } } != null

        override fun isLocalActive(): Boolean = playbackStateHolder.state.value.isLocallyActive()

        override fun isPlaying(): Boolean = playbackStateHolder.state.value.isPlaying

        override suspend fun transfer(): Boolean = withContext(Dispatchers.IO) { spirc.transfer() }

        override suspend fun awaitLocalActive(timeout: Duration): Boolean =
            withTimeoutOrNull(timeout) {
                playbackStateHolder.state.first { it.isLocallyActive() }
            } != null

        override suspend fun play(): Boolean = withContext(Dispatchers.Main) { spirc.playerPlay() }
    })

    /** Whether a play press from this controller should become a takeover. */
    fun interceptsPlayPress(fromAndroidAuto: Boolean): Boolean = shouldTakeOverOnPlayPress(
        enabled = enabled.value,
        fromAndroidAuto = fromAndroidAuto,
        localPlaybackAllowed = playbackStateHolder.localPlaybackAllowed,
        isPlaying = playbackStateHolder.state.value.isPlaying,
    )

    /**
     * Starts a takeover in the background. Overlapping requests are merged.
     * With [resumeRemoteOnFailure], a failed takeover still sends the play to the
     * device that owns playback, as the press would have done without this feature.
     */
    fun request(
        trigger: String,
        resumeRemoteOnFailure: Boolean = false,
        before: (suspend () -> Unit)? = null,
    ) {
        scope.launch {
            before?.invoke()
            Log.i(TAG, "takeover requested by $trigger")
            val result = try {
                runner.run(play = true)
            } catch (error: Exception) {
                TakeoverResult.Failed(error.message ?: error.javaClass.simpleName)
            }
            Log.i(TAG, "takeover ($trigger): $result")
            if (resumeRemoteOnFailure && result is TakeoverResult.Failed) {
                withContext(Dispatchers.Main) { spirc.playerPlay() }
            }
        }
    }

    private fun PlaybackState.isLocallyActive() =
        owner == PlaybackOwner.LOCAL && isActiveDevice

    companion object {
        private const val TAG = "AutoTakeover"
    }
}
