package io.github.danielwoww.outify.switcher

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds

/** Finds the Outify mods installed on this phone, running or not. */
fun findMods(context: Context): List<Mod> {
    val pm = context.packageManager
    // The mods declare their playback service with this action (see their manifests).
    val intent = Intent(MediaSessionService.SERVICE_INTERFACE)
    @Suppress("DEPRECATION")
    return pm.queryIntentServices(intent, 0)
        .mapNotNull { it.serviceInfo }
        .filter { it.packageName.startsWith(Protocol.MOD_PACKAGE_PREFIX) && it.packageName != context.packageName }
        .map { info ->
            Mod(
                packageName = info.packageName,
                serviceClass = info.name,
                label = info.applicationInfo.loadLabel(pm).toString(),
            )
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label }
}

/**
 * A connection to one mod's media session. Connecting binds the mod's playback
 * service, which starts the mod and its Spotify Connect device if it was asleep.
 */
class ModLink private constructor(val mod: Mod, val controller: MediaController) {

    suspend fun send(action: String, args: Bundle = Bundle.EMPTY): Result<Bundle> {
        val result = try {
            withTimeout(COMMAND_TIMEOUT) {
                controller.sendCustomCommand(SessionCommand(action, Bundle.EMPTY), args).await()
            }
        } catch (e: Exception) {
            return Result.failure(e)
        }
        return if (result.resultCode == SessionResult.RESULT_SUCCESS) {
            Result.success(result.extras)
        } else {
            val message = result.extras.getString(Protocol.EXTRA_ERROR) ?: "error ${result.resultCode}"
            Result.failure(IllegalStateException("${mod.label}: $message"))
        }
    }

    /** Whether this mod lets us send the switcher commands (it has the switcher update). */
    val supportsSwitcher: Boolean
        get() = controller.isSessionCommandAvailable(SessionCommand(Protocol.TAKE_OVER, Bundle.EMPTY))

    /** Whether this mod accepts [action] from us (newer commands need a newer mod). */
    fun supports(action: String): Boolean =
        controller.isSessionCommandAvailable(SessionCommand(action, Bundle.EMPTY))

    fun release() = controller.release()

    companion object {
        private const val TAG = "ModLink"
        private val CONNECT_TIMEOUT = 15.seconds

        // Waking a mod and starting Connect can take a while; transfers have their own 30 s limit.
        private val COMMAND_TIMEOUT = 45.seconds

        /** [onDisconnected] runs when the mod's session goes away (its process died or it was stopped). */
        suspend fun connect(context: Context, mod: Mod, onDisconnected: () -> Unit = {}): ModLink {
            val token = SessionToken(context, ComponentName(mod.packageName, mod.serviceClass))
            val future = MediaController.Builder(context, token)
                .setListener(object : MediaController.Listener {
                    override fun onDisconnected(controller: MediaController) = onDisconnected()
                })
                .buildAsync()
            val controller = try {
                withTimeout(CONNECT_TIMEOUT) { future.await() }
            } catch (e: Exception) {
                MediaController.releaseFuture(future)
                throw e
            }
            Log.i(TAG, "connected to ${mod.packageName}")
            return ModLink(mod, controller)
        }
    }
}
