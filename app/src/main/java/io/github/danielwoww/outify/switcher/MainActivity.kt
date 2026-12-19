package io.github.danielwoww.outify.switcher

import android.app.Activity
import android.os.Bundle
import android.widget.ScrollView
import android.widget.TextView

/** A status page: the app itself is used from Android Auto. */
class MainActivity : Activity() {
    override fun onResume() {
        super.onResume()
        val mods = findMods(this)
        val text = buildString {
            appendLine(getString(R.string.intro))
            appendLine()
            appendLine(getString(R.string.mods_found, mods.size))
            mods.forEach { appendLine("• ${it.label}  (${it.packageName})") }
            if (mods.isEmpty()) appendLine(getString(R.string.error_no_mods))
        }
        val padding = (16 * resources.displayMetrics.density).toInt()
        setContentView(ScrollView(this).apply {
            addView(TextView(this@MainActivity).apply {
                setPadding(padding, padding, padding, padding)
                textSize = 16f
                this.text = text
            })
        })
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.app_name)
    }
}
