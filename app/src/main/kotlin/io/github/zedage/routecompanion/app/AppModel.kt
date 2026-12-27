package io.github.zedage.routecompanion.app

import android.app.Application
import android.content.Context
import android.location.Location
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.zedage.routecompanion.core.Category
import io.github.zedage.routecompanion.core.Gpx
import io.github.zedage.routecompanion.core.GpxException
import io.github.zedage.routecompanion.core.RoutePlaces
import io.github.zedage.routecompanion.core.RouteProgress
import io.github.zedage.routecompanion.core.Track
import io.github.zedage.routecompanion.core.UpcomingPlace
import io.github.zedage.routecompanion.core.upcoming
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val FOLLOW_AGAIN_MS = 20_000L

val CORRIDORS_M = listOf(500, 1_000, 2_000, 5_000, 10_000, 20_000)

/** A part of the map: its centre and zoom. */
class MapSection(val lat: Double, val lon: Double, val zoom: Double)

class AppModel(private val app: Application) : AndroidViewModel(app) {
    private val prefs = app.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val store = RegionStore(app.filesDir)
    private val gpxFile = File(app.filesDir, "route.gpx")
    private var progress: RouteProgress? = null
    private var work: Job? = null

    var regions by mutableStateOf(store.load())
        private set

    /** Copied part of the map file, null if nothing is copied. */
    var importing by mutableStateOf<Float?>(null)
        private set
    var computing by mutableStateOf(false)
        private set
    var trackChoice by mutableStateOf<List<Track>?>(null)
        private set
    var route by mutableStateOf<RoutePlaces?>(null)
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    var category by mutableStateOf(Category.entries[prefs.getInt("category", 0).coerceIn(Category.entries.indices)])
        private set
    var corridorM by mutableStateOf(prefs.getInt("corridor", 5_000).takeIf { it in CORRIDORS_M } ?: 5_000)
        private set

    var colorMode by mutableStateOf(ColorMode.entries.find { it.name == prefs.getString("colors", null) } ?: ColorMode.LIGHT)
        private set

    var location by mutableStateOf<Location?>(null)
        private set

    /** Direction of travel in degrees, null until known. Stays while standing, so that the map does not turn at a red light. */
    var heading by mutableStateOf<Float?>(null)
        private set
    private var headingFrom: Location? = null

    /** While following: map tilted, direction of travel on top. Otherwise flat with north on top. */
    var view3d by mutableStateOf(prefs.getBoolean("3d", true))
        private set

    /** The zoom the rider chose last, for each of the two views. */
    private var zoom3d = prefs.getFloat("zoom3d", 14f)
    private var zoomFlat = prefs.getFloat("zoomFlat", 11f)
    val zoom: Double get() = (if (view3d) zoom3d else zoomFlat).toDouble()

    /** What the map showed last, to continue there after a restart. Null for a new route. */
    var view: MapSection? = prefs.getString("view", null)?.split(' ')?.mapNotNull(String::toDoubleOrNull)
        ?.takeIf { it.size == 3 }?.let { MapSection(it[0], it[1], it[2]) }

    /** Position on the route, rounded down to 100 m so that the list does not change every second. */
    var positionM by mutableStateOf(0.0)
        private set
    var onRoute by mutableStateOf(false)
        private set
    var wasOnRoute by mutableStateOf(false)
        private set
    var locked by mutableStateOf(false)

    /** The map moves with the position. Starts by itself on the route, ends when the map is moved by hand. */
    var follow by mutableStateOf(false)
        private set
    private var movedByHand = false
    private var untouchedMs = 0L
    var listOpen by mutableStateOf(false)
    var selected by mutableStateOf<UpcomingPlace?>(null)

    val list: List<UpcomingPlace> by derivedStateOf {
        route?.let { upcoming(it.places, category, positionM, corridorM.toDouble()) }.orEmpty()
    }

    /** The next place of each category, for the small symbols on the map. */
    val next: Map<Category, UpcomingPlace?> by derivedStateOf {
        Category.entries.associateWith { c -> route?.let { upcoming(it.places, c, positionM, corridorM.toDouble()).firstOrNull() } }
    }

    init {
        if (regions.isNotEmpty() && gpxFile.exists()) {
            launchWork { computeSaved() }
        }
    }

    /** Opens the list of a category, or closes it if it is already open. */
    fun toggleList(value: Category) {
        listOpen = !listOpen || selected != null || value != category
        category = value
        selected = null
        prefs.edit { putInt("category", value.ordinal) }
    }

    fun chooseCorridor(metres: Int) {
        corridorM = metres
        selected = null
        prefs.edit { putInt("corridor", metres) }
    }

    fun chooseColors(mode: ColorMode) {
        colorMode = mode
        prefs.edit { putString("colors", mode.name) }
    }

    fun toggleView3d() {
        view3d = !view3d
        prefs.edit { putBoolean("3d", view3d) }
    }

    fun keepZoom(value: Double) {
        if (view3d) zoom3d = value.toFloat() else zoomFlat = value.toFloat()
        prefs.edit { putFloat("zoom3d", zoom3d).putFloat("zoomFlat", zoomFlat) }
    }

    fun saveView() = prefs.edit { putString("view", view?.run { "$lat $lon $zoom" }) }

    /** Back to the own position, away from a chosen place. */
    fun followPosition() {
        selected = null
        startFollowing()
    }

    private fun startFollowing() {
        follow = true
        movedByHand = false
    }

    /** The map was moved by hand. It follows again after riding for a while without touching the screen. */
    fun pauseFollowing() {
        follow = false
        movedByHand = true
        untouchedMs = 0
    }

    fun touched() {
        untouchedMs = 0
    }

    /** Counts only time in motion: at a red light the rider can look at the map as long as it takes. */
    private fun followAgain(new: Location) {
        val last = location ?: return
        if (!movedByHand) return
        val ms = (new.elapsedRealtimeNanos - last.elapsedRealtimeNanos) / 1_000_000
        if (ms <= 0) return
        val speed = if (new.hasSpeed()) new.speed else last.distanceTo(new) * 1000 / ms
        if (speed > 3) untouchedMs += ms.coerceAtMost(3_000)
        if (untouchedMs >= FOLLOW_AGAIN_MS) startFollowing()
    }

    fun importRegion(uri: Uri) = launchWork {
        importing = 0f
        try {
            withContext(Dispatchers.IO) {
                val size = size(uri)
                val input = app.contentResolver.openInputStream(uri) ?: throw IOException()
                input.use {
                    var shown = 0L
                    store.import(it) { copied ->
                        val percent = if (size > 0) (copied * 100 / size).coerceAtMost(100) else 0
                        if (percent != shown) {
                            shown = percent
                            importing = percent / 100f
                        }
                    }
                }
            }
            regions = withContext(Dispatchers.IO) { store.load() }
        } finally {
            importing = null
        }
        if (gpxFile.exists()) computeSaved()
    }

    fun deleteRegion(region: Region) = launchWork {
        withContext(Dispatchers.IO) { store.delete(region) }
        regions -= region
        // The map still shows the deleted files
        route = null
        if (gpxFile.exists()) computeSaved()
    }

    fun openGpx(uri: Uri) = launchWork {
        val tracks = withContext(Dispatchers.IO) {
            val part = File(app.filesDir, "route.part")
            try {
                (app.contentResolver.openInputStream(uri) ?: throw IOException()).use { input ->
                    part.outputStream().use { input.copyTo(it) }
                }
                // Replaces the last route only if the new one can be read
                part.inputStream().use(Gpx::read).also { part.renameTo(gpxFile) }
            } finally {
                part.delete()
            }
        }
        if (tracks.size == 1) start(tracks, 0) else trackChoice = tracks
    }

    fun chooseTrack(index: Int) {
        val tracks = trackChoice ?: return
        trackChoice = null
        launchWork { start(tracks, index) }
    }

    private suspend fun start(tracks: List<Track>, index: Int) {
        prefs.edit { putInt("track", index) }
        view = null
        compute(tracks[index])
    }

    /** The last route again, with the regions there are now. */
    private suspend fun computeSaved() {
        val tracks = withContext(Dispatchers.IO) { gpxFile.inputStream().use(Gpx::read) }
        compute(tracks[prefs.getInt("track", 0).coerceIn(tracks.indices)])
    }

    private suspend fun compute(track: Track) {
        if (regions.isEmpty()) return
        computing = true
        selected = null
        try {
            val result = withContext(Dispatchers.Default) { RoutePlaces.compute(regions.map { it.dir }, track) }
            if (result.gaps.sumOf { it.toM - it.fromM } > track.lengthM * 0.95) {
                error = R.string.error_no_road
                return
            }
            progress = RouteProgress(track)
            positionM = 0.0
            onRoute = false
            wasOnRoute = false
            follow = locked
            movedByHand = false
            route = result
            location?.let(::locate)
        } finally {
            computing = false
        }
    }

    fun locate(new: Location) {
        turn(new)
        followAgain(new)
        location = new
        val p = progress ?: return
        val bearing = if (new.hasBearing() && new.hasSpeed() && new.speed > 3) new.bearing.toDouble() else null
        p.update(new.latitude, new.longitude, new.elapsedRealtimeNanos / 1_000_000, bearing)
        onRoute = p.onRoute
        if (p.onRoute) {
            if (!wasOnRoute) startFollowing()
            wasOnRoute = true
            positionM = Math.floor(p.positionM / 100) * 100
        }
    }

    private fun turn(new: Location) {
        val from = headingFrom
        if (new.hasBearing() && new.hasSpeed() && new.speed > 2) {
            heading = new.bearing
        } else if (from == null) {
            headingFrom = new
            return
        } else if (from.distanceTo(new) > maxOf(30f, 2 * new.accuracy)) {
            // Not every phone reports a direction
            heading = (from.bearingTo(new) + 360) % 360
        } else {
            return
        }
        headingFrom = new
    }

    private fun size(uri: Uri): Long = app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
        ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else -1 } ?: -1

    /** One job at a time. Turns failures into a message. */
    private fun launchWork(block: suspend () -> Unit) {
        if (work?.isActive == true) return
        error = null
        work = viewModelScope.launch {
            try {
                block()
            } catch (e: GpxException) {
                error = when (e.reason) {
                    GpxException.Reason.UNREADABLE -> R.string.error_gpx
                    GpxException.Reason.EMPTY -> R.string.error_gpx_empty
                    GpxException.Reason.ROUTE_WITHOUT_SHAPE -> R.string.error_gpx_shape
                }
            } catch (_: NotTheSameRegionException) {
                error = R.string.error_update
            } catch (_: NotARegionException) {
                error = R.string.error_region
            } catch (_: IOException) {
                error = R.string.error_storage
            } catch (_: SecurityException) {
                error = R.string.error_storage
            } catch (_: OutOfMemoryError) {
                error = R.string.error_memory
            }
        }
    }
}
