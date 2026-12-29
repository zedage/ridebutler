package io.github.zedage.ridebutler.app

import android.app.Application
import android.app.DownloadManager
import android.net.ConnectivityManager
import androidx.core.net.toUri
import io.github.zedage.ridebutler.core.Catalog
import io.github.zedage.ridebutler.core.Part
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The only place where the app uses the internet. It asks for files with fixed addresses at GitHub and sends nothing about the
 * rider: no position, no route, no number of the phone.
 */
class Downloads(private val app: Application) {
    private val manager = app.getSystemService(DownloadManager::class.java)
    private val network = app.getSystemService(ConnectivityManager::class.java)

    val isOnline get() = network.activeNetwork != null

    /** Data may cost something: mobile, or the hotspot of another phone. */
    val isMetered get() = network.isActiveNetworkMetered

    /** What there is to load. */
    fun catalog(): Catalog = open("$MAPS/index.tsv") { input ->
        val bytes = input.readNBytesOf(MAX_INDEX)
        Catalog.parse(bytes.decodeToString()) ?: throw IOException("Not an index")
    }

    /** The newest version of the app, null if none is published. GitHub answers with the address of its page. */
    fun newestVersion(): String? {
        val connection = connect(NEWEST_APP)
        try {
            connection.requestMethod = "HEAD"
            connection.instanceFollowRedirects = false
            connection.responseCode
            return connection.getHeaderField("Location")?.let { Regex("/releases/tag/v?(\\d+(\\.\\d+)*)$").find(it) }?.groupValues?.get(1)
        } finally {
            connection.disconnect()
        }
    }

    /** Loads a small file at once. It only gets its name when it is complete and right. */
    fun load(part: Part, target: File) {
        val copy = File.createTempFile("load", null, app.cacheDir)
        try {
            open("$MAPS/${part.file}") { input -> copy.outputStream().use { input.copyTo(it) } }
            if (!part.matches(copy)) throw IOException("Damaged: ${part.file}")
            target.parentFile?.mkdirs()
            if (!copy.renameTo(target)) throw IOException("Cannot move ${part.file}")
        } finally {
            copy.delete()
        }
    }

    /** Leaves a large file to Android, which goes on when the app is closed or the connection breaks. Returns its number there. */
    fun enqueue(part: Part, title: String, isMeteredAllowed: Boolean): Long {
        val target = file(part)
        target.delete()
        val request = DownloadManager.Request("$MAPS/${part.file}".toUri())
            .setTitle(title)
            .setDestinationInExternalFilesDir(app, null, "$FOLDER/${part.file}")
            .setAllowedOverMetered(isMeteredAllowed)
            .setAllowedOverRoaming(isMeteredAllowed)
        return manager.enqueue(request)
    }

    class State(val bytes: Long, val isDone: Boolean, val isFailed: Boolean)

    /** Without those that were cancelled in the notification of Android. */
    fun states(ids: LongArray): Map<Long, State> = buildMap {
        manager.query(DownloadManager.Query().setFilterById(*ids))?.use {
            val id = it.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
            val status = it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            val bytes = it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            while (it.moveToNext()) {
                val now = it.getInt(status)
                put(it.getLong(id), State(it.getLong(bytes), now == DownloadManager.STATUS_SUCCESSFUL, now == DownloadManager.STATUS_FAILED))
            }
        }
    }

    /** Also deletes what was loaded. */
    fun remove(ids: LongArray) {
        manager.remove(*ids)
    }

    fun file(part: Part) = File(folder(), part.file)

    /** For the loaded files and the copy of them inside the app. */
    fun hasSpaceFor(bytes: Long) = minOf(folder().usableSpace, app.filesDir.usableSpace) > bytes * 2 + SPARE

    private fun folder() = File(app.getExternalFilesDir(null) ?: throw IOException("No storage"), FOLDER).apply { mkdirs() }

    private fun connect(address: String) = (URL(address).openConnection() as HttpURLConnection).apply {
        connectTimeout = TIMEOUT_MS
        readTimeout = TIMEOUT_MS
    }

    private fun <T> open(address: String, read: (InputStream) -> T): T {
        val connection = connect(address)
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("${connection.responseCode} $address")
            return connection.inputStream.use(read)
        } finally {
            connection.disconnect()
        }
    }

    /** Android 10 to 12 have no readNBytes. */
    private fun InputStream.readNBytesOf(max: Int): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(1 shl 14)
        while (true) {
            val n = read(buffer)
            if (n < 0) return out.toByteArray()
            out.write(buffer, 0, n)
            if (out.size() > max) throw IOException("Too long")
        }
    }

    companion object {
        private const val MAPS = "https://github.com/zedage/ridebutler-maps/releases/download/data"

        /** Also the page that opens in the browser. */
        const val NEWEST_APP = "https://github.com/zedage/ridebutler/releases/latest"

        /** Opens in the browser. Google Play wants this link inside the app. */
        const val PRIVACY = "https://github.com/zedage/ridebutler/blob/main/docs/privacy.md"
        private const val FOLDER = "maps"
        private const val TIMEOUT_MS = 15_000
        private const val MAX_INDEX = 1 shl 20
        private const val SPARE = 200L shl 20
    }
}
