package io.github.zedage.ridebutler.app

import android.app.Application
import android.content.SharedPreferences
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import io.github.zedage.ridebutler.core.Catalog
import io.github.zedage.ridebutler.core.Offer
import io.github.zedage.ridebutler.core.Part
import io.github.zedage.ridebutler.core.Region
import io.github.zedage.ridebutler.core.isNewer
import java.io.File
import java.io.IOException
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Maps to load, newer places and newer versions of the app. */
class Updates(
    private val app: Application,
    private val prefs: SharedPreferences,
    private val scope: CoroutineScope,
    private val regions: () -> List<Region>,
    private val onError: (Int) -> Unit,
    /** All parts of a map are here. Calls [forget] when it is copied or refused. */
    private val onMap: (Offer, List<File>) -> Unit,
    /** New places wait in [waiting]. */
    private val onPlaces: () -> Unit,
) {
    private val downloads = Downloads(app)
    private val waitingDir = File(app.filesDir, "waiting")
    private val version = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()

    /** The app looks for updates by itself. */
    var isOn by mutableStateOf(prefs.getBoolean("updates", true))
        private set
    var catalog by mutableStateOf<Catalog?>(null)
        private set
    var isLooking by mutableStateOf(false)
        private set

    @get:StringRes
    var problem by mutableStateOf<Int?>(null)
        private set

    /** Google Play updates the app itself and forbids any other way. The first installation may have been from GitHub. */
    private val isFromPlay = installer() == "com.android.vending"

    /** A version of the app on GitHub that is newer than this one. */
    var newVersion by mutableStateOf(prefs.getString("version", null)?.takeIf { !isFromPlay && isNewer(it, version) })
        private set

    /** The rider has not been told about [newVersion] yet. */
    var isVersionNews by mutableStateOf(newVersion != null && newVersion != prefs.getString("toldVersion", null))
        private set

    /** New places that would cost mobile data, until the rider answers. */
    var placesQuestion by mutableStateOf<List<Offer>?>(null)
        private set

    /** A map on its way: its parts by their number at Android. */
    private class Running(val offer: Offer, val ids: List<Long>)

    private var running by mutableStateOf(prefs.getStringSet("downloads", null).orEmpty().mapNotNull(::read))
    private var loaded by mutableStateOf<Map<String, Float>>(emptyMap())
    private val installing = mutableSetOf<String>()
    private var polling: Job? = null
    private var checking: Job? = null
    private var looking: Job? = null

    private fun installer(): String? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
        app.packageManager.getInstallSourceInfo(app.packageName).installingPackageName
    } else {
        @Suppress("DEPRECATION")
        app.packageManager.getInstallerPackageName(app.packageName)
    }

    fun switch(value: Boolean) {
        isOn = value
        prefs.edit { putBoolean("updates", value) }
        if (value) check()
    }

    /** Loaded part of a map, null if it is not being loaded. */
    fun progress(id: String): Float? = if (running.any { it.offer.id == id }) loaded[id] ?: 0f else null

    /** Asks for the list of all maps, because the rider wants to see it. */
    fun look() {
        if (looking?.isActive == true) return
        looking = scope.launch {
            isLooking = true
            problem = null
            try {
                catalog = withContext(Dispatchers.IO) { downloads.catalog() }
            } catch (_: IOException) {
                problem = R.string.error_no_list
            } finally {
                isLooking = false
            }
        }
    }

    /** Once a day, at once after an update of the app because it may need new data, and silent if there is no connection. */
    fun check() {
        if (!isOn || checking?.isActive == true || !downloads.isOnline) return
        if (prefs.getString("checkedBy", null) == version && abs(System.currentTimeMillis() - prefs.getLong("checked", 0)) < DAY_MS) return
        checking = scope.launch {
            try {
                val newest = if (isFromPlay) null else withContext(Dispatchers.IO) { downloads.newestVersion() }?.takeIf { isNewer(it, version) }
                newVersion = newest
                isVersionNews = newest != null && newest != prefs.getString("toldVersion", null)
                prefs.edit { putString("version", newest) }
                if (regions().isNotEmpty()) {
                    val found = withContext(Dispatchers.IO) { downloads.catalog() }
                    catalog = found
                    val new = regions().mapNotNull(found::newPlaces).filter { !waitingFile(it).isFile }
                    if (new.isNotEmpty()) {
                        if (!downloads.isMetered) loadPlaces(new) else if (new.maxOf { it.date } != prefs.getString("askedPlaces", null)) placesQuestion = new
                    }
                }
                prefs.edit { putLong("checked", System.currentTimeMillis()).putString("checkedBy", version) }
            } catch (_: IOException) {
                // Next time
            }
        }
    }

    fun answerPlaces(isYes: Boolean) {
        val new = placesQuestion ?: return
        placesQuestion = null
        prefs.edit { putString("askedPlaces", new.maxOf { it.date }) }
        if (isYes) scope.launch { try { loadPlaces(new) } catch (_: IOException) { onError(R.string.error_download) } }
    }

    private suspend fun loadPlaces(offers: List<Offer>) {
        withContext(Dispatchers.IO) {
            for (o in offers) {
                val old = waiting().filter { it.name.startsWith("${o.id}.") }
                downloads.load(o.parts.single(), waitingFile(o))
                old.forEach { it.delete() }
            }
        }
        onPlaces()
    }

    /** Places that are loaded but not used yet: nothing changes in the list while riding. */
    fun waiting(): List<File> = waitingDir.listFiles().orEmpty().toList()

    private fun waitingFile(o: Offer) = File(waitingDir, "${o.id}.${o.date}.zip")

    fun toldVersion() {
        isVersionNews = false
        prefs.edit { putString("toldVersion", newVersion) }
    }

    /** Loading now would cost mobile data. */
    val isMetered get() = downloads.isMetered

    fun load(offer: Offer, isMeteredAllowed: Boolean) {
        if (progress(offer.id) != null) return
        try {
            if (!downloads.hasSpaceFor(running.sumOf { it.offer.bytes } + offer.bytes)) return onError(R.string.error_space)
            running += Running(offer, offer.parts.map { downloads.enqueue(it, mapName(app.resources, offer.name), isMeteredAllowed) })
            save()
        } catch (_: IOException) {
            onError(R.string.error_storage)
        }
    }

    /** Ends a download, or tidies up after its map was copied. */
    fun forget(id: String) {
        val r = running.find { it.offer.id == id } ?: return
        running -= r
        loaded -= id
        installing -= id
        save()
        downloads.remove(r.ids.toLongArray())
    }

    /** Being copied already, too late to cancel. */
    fun isInstalling(id: String) = loaded[id] == 1f

    /** Looks how far the downloads are. Called every second while the app is visible. */
    fun poll() {
        if (running.isEmpty() || polling?.isActive == true) return
        polling = scope.launch {
            for (r in running) {
                if (r.offer.id in installing) continue
                val states = withContext(Dispatchers.IO) { downloads.states(r.ids.toLongArray()) }
                // Cancelled here while asking
                if (r !in running) continue
                when {
                    states.size < r.ids.size -> forget(r.offer.id) // cancelled in the notification
                    states.values.any { it.isFailed } -> {
                        forget(r.offer.id)
                        onError(R.string.error_download)
                    }
                    states.values.all { it.isDone } -> {
                        installing += r.offer.id
                        loaded += r.offer.id to 1f
                        onMap(r.offer, r.offer.parts.map(downloads::file))
                    }
                    else -> loaded += r.offer.id to (states.values.sumOf { it.bytes }.toFloat() / r.offer.bytes).coerceAtMost(0.99f)
                }
            }
        }
    }

    private fun save() = prefs.edit { putStringSet("downloads", running.map(::write).toSet()) }

    private fun write(r: Running) = (
        listOf(r.offer.id, r.offer.name, r.offer.date) + r.offer.parts.zip(r.ids).flatMap { (p, id) -> listOf(id, p.file, p.bytes, p.sha256) }
        ).joinToString("\t")

    private fun read(line: String): Running? {
        val f = line.split('\t')
        if (f.size < 7) return null
        val parts = f.drop(3).chunked(4)
        return Running(Offer(f[0], f[1], f[2], parts.map { Part(it[1], it[2].toLong(), it[3]) }), parts.map { it[0].toLong() })
    }

    private companion object {
        const val DAY_MS = 24 * 3_600_000L
    }
}
