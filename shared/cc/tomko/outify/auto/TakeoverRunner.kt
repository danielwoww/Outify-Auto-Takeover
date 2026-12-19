package cc.tomko.outify.auto

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

/**
 * What the takeover needs from the app. Kept small so the logic can be tested
 * without librespot, and shared between the Outify mods.
 */
interface TakeoverPort {
    /** Waits until the Connect runtime can take commands. */
    suspend fun awaitReady(timeout: Duration): Boolean

    /** True when this device owns Spotify playback. */
    fun isLocalActive(): Boolean

    fun isPlaying(): Boolean

    /** Asks Spotify Connect to move the current session to this device. */
    suspend fun transfer(): Boolean

    suspend fun awaitLocalActive(timeout: Duration): Boolean

    suspend fun play(): Boolean
}

sealed interface TakeoverResult {
    data object AlreadyActive : TakeoverResult
    data class TookOver(val retried: Boolean) : TakeoverResult
    data class Failed(val reason: String) : TakeoverResult

    /** Another takeover was already running; this request was dropped. */
    data object Busy : TakeoverResult
}

/**
 * Moves Spotify playback to this device.
 *
 * Spotify (the official app) tends to claim the Connect session right after the
 * car connects, so after a successful transfer the runner waits [settleDelay] and
 * takes playback back once if it was lost. It never transfers more than twice per run.
 */
class TakeoverRunner(
    private val port: TakeoverPort,
    private val readyTimeout: Duration = 15.seconds,
    private val activeTimeout: Duration = 8.seconds,
    private val settleDelay: Duration = 2_500.milliseconds,
) {
    private val mutex = Mutex()

    suspend fun run(play: Boolean = true): TakeoverResult {
        if (!mutex.tryLock()) return TakeoverResult.Busy
        try {
            if (!port.awaitReady(readyTimeout)) return TakeoverResult.Failed("Connect is not ready")

            if (port.isLocalActive()) {
                if (play && !port.isPlaying()) port.play()
                return TakeoverResult.AlreadyActive
            }

            var transfers = 0
            suspend fun transferAndWait(): Boolean {
                transfers++
                return port.transfer() && port.awaitLocalActive(activeTimeout)
            }

            if (!transferAndWait() && !transferAndWait()) {
                return TakeoverResult.Failed("Spotify did not hand playback over")
            }
            if (play && !port.isPlaying()) port.play()

            if (transfers == 1) {
                delay(settleDelay)
                if (!port.isLocalActive()) {
                    if (!transferAndWait()) {
                        return TakeoverResult.Failed("Spotify took playback back")
                    }
                    if (play && !port.isPlaying()) port.play()
                }
            }
            return TakeoverResult.TookOver(retried = transfers > 1)
        } finally {
            mutex.unlock()
        }
    }
}

/**
 * Whether a play/pause press from a controller should take playback over instead
 * of being sent to the device that is playing now.
 *
 * Only Android Auto presses do this, only while another device (or nothing yet)
 * owns playback, and only when that press means "play": pausing Spotify from the
 * car must still pause it.
 */
fun shouldTakeOverOnPlayPress(
    enabled: Boolean,
    fromAndroidAuto: Boolean,
    localPlaybackAllowed: Boolean,
    isPlaying: Boolean,
): Boolean = enabled && fromAndroidAuto && !localPlaybackAllowed && !isPlaying
