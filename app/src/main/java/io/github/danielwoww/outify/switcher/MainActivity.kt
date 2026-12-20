package io.github.danielwoww.outify.switcher

import android.app.Activity
import android.content.ComponentName
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch

/**
 * Status page, plus the same Devices and Playlists lists Android Auto shows. It browses this
 * app's own [SwitcherService], so tapping a device here takes the same path as in the car.
 */
@UnstableApi
class MainActivity : Activity() {
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var browser: MediaBrowser? = null
    private lateinit var status: TextView
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.app_name)
        val padding = (16 * resources.displayMetrics.density).toInt()
        status = TextView(this).apply { textSize = 16f }
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val refresh = Button(this).apply {
            text = getString(R.string.refresh)
            setOnClickListener { scope.launch { loadDevices() } }
        }
        setContentView(ScrollView(this).apply {
            addView(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(padding, padding, padding, padding)
                addView(status)
                addView(refresh)
                addView(list)
            })
        })
    }

    override fun onStart() {
        super.onStart()
        val mods = findMods(this)
        status.text = buildString {
            appendLine(getString(R.string.intro))
            appendLine()
            appendLine(getString(R.string.mods_found, mods.size))
            mods.forEach { appendLine("• ${it.label}  (${it.packageName})") }
            if (mods.isEmpty()) appendLine(getString(R.string.error_no_mods))
        }
        scope.launch {
            val token = SessionToken(this@MainActivity, ComponentName(this@MainActivity, SwitcherService::class.java))
            browser = MediaBrowser.Builder(this@MainActivity, token).buildAsync().await()
            loadDevices()
        }
    }

    override fun onStop() {
        browser?.release()
        browser = null
        super.onStop()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private suspend fun loadDevices() {
        val browser = browser ?: return
        list.removeAllViews()
        list.addView(TextView(this).apply { text = getString(R.string.loading) })
        val devices = browser.getChildren(MediaIds.DEVICES, 0, 100, null).await()
        list.removeAllViews()
        devices.value.orEmpty().forEach { item -> list.addView(deviceButton(item)) }
        list.addView(TextView(this).apply { text = "\n" + getString(R.string.playlists); textSize = 18f })
        val playlists = browser.getChildren(MediaIds.PLAYLISTS, 0, 500, null).await()
        playlists.value.orEmpty().forEach { item -> list.addView(deviceButton(item)) }
    }

    private fun deviceButton(item: MediaItem) = Button(this).apply {
        isAllCaps = false
        text = "${item.mediaMetadata.title}\n${item.mediaMetadata.subtitle ?: ""}"
        setOnClickListener {
            // Android Auto's tap ("play from media id") reaches the service as a set-media-item
            // request; the service switches (or starts the playlist) and ignores the item itself.
            browser?.setMediaItem(item)
            scope.launch {
                delay(1_000)
                loadDevices()
            }
        }
    }
}
