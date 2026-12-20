package io.github.danielwoww.outify.switcher

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.FileNotFoundException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Serves playlist covers to Android Auto, which only loads content:// artwork.
 * The cover URL rides in the content uri; the image is downloaded once and cached.
 * Only Spotify's image host is fetched.
 */
class ArtProvider : ContentProvider() {

    override fun onCreate() = true

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val url = uri.getQueryParameter(PARAM_URL) ?: throw FileNotFoundException("no url")
        if (!isAllowed(url)) throw FileNotFoundException("host not allowed")
        val context = context ?: throw FileNotFoundException("no context")
        val dir = File(context.cacheDir, "art").apply { mkdirs() }
        val file = File(dir, sha1(url))
        if (!file.exists() || file.length() == 0L) download(url, file)
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    private fun download(url: String, file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            val connection = URL(url).openConnection() as HttpURLConnection
            connection.connectTimeout = 5_000
            connection.readTimeout = 10_000
            connection.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it) } }
            if (!tmp.renameTo(file)) throw FileNotFoundException("cache write failed")
        } catch (e: Exception) {
            tmp.delete()
            Log.w(TAG, "cover download failed: $url", e)
            throw FileNotFoundException("download failed")
        }
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
    override fun update(uri: Uri, v: ContentValues?, s: String?, a: Array<String>?) = 0

    companion object {
        private const val TAG = "ArtProvider"
        private const val PARAM_URL = "url"

        fun uriFor(context: Context, url: String): Uri? = url.takeIf(::isAllowed)?.let {
            Uri.Builder()
                .scheme("content")
                .authority("${context.packageName}.art")
                .appendPath("cover")
                .appendQueryParameter(PARAM_URL, it)
                .build()
        }

        private fun isAllowed(url: String): Boolean = runCatching {
            val u = URL(url)
            u.protocol == "https" && (u.host == "i.scdn.co" || u.host.endsWith(".scdn.co") || u.host.endsWith(".spotifycdn.com"))
        }.getOrDefault(false)

        private fun sha1(text: String): String =
            MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }
}
